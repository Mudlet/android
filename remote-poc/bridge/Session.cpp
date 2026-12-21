#include "Session.h"

#include "Identity.h"

#include <QCoreApplication>
#include <QHostInfo>
#include <QLocalSocket>
#include <QPointer>
#include <QRegularExpression>
#include <QTimer>
#include <QtEndian>

#include <rtc/rtc.hpp>

namespace {
// Above this the engine's socket is left unread, so its own flow control sees the phone lagging
constexpr size_t pauseAbove = 1024 * 1024;
constexpr size_t resumeBelow = 256 * 1024;
constexpr int openTimeoutMs = 30000;
} // namespace

Session::Session(const Identity& identity, const QStringList& iceServers, quint16 udpPort, const QString& engineSocket, QObject* parent)
: QObject(parent)
, mEngineSocket(engineSocket)
{
    rtc::Configuration config;
    for (const QString& server : iceServers) {
        config.iceServers.emplace_back(server.toStdString());
    }
    config.certificatePemFile = identity.certificatePath().toStdString();
    config.keyPemFile = identity.keyPath().toStdString();
    if (udpPort) {
        // One port for every phone, so a firewall needs only one rule
        config.enableIceUdpMux = true;
        config.portRangeBegin = udpPort;
        config.portRangeEnd = udpPort;
    }
    mPeer = std::make_shared<rtc::PeerConnection>(config);

    QTimer::singleShot(openTimeoutMs, this, [this] {
        if (!mChannel) {
            finish(QStringLiteral("no direct path found within %1 s").arg(openTimeoutMs / 1000));
        }
    });
}

Session::~Session()
{
    mFinished = true;
    if (mChannel) {
        mChannel->resetCallbacks();
        mChannel->close();
    }
    mPeer->resetCallbacks();
    mPeer->close();
}

// libdatachannel calls back on its own threads; everything else here runs on the main thread
void Session::post(std::function<void()> fn)
{
    QMetaObject::invokeMethod(qApp, std::move(fn), Qt::QueuedConnection);
}

void Session::start(const QString& offerSdp, std::function<void(QString)> onAnswer)
{
    const QPointer<Session> self(this);
    mPeer->onGatheringStateChange([self, peer = std::weak_ptr(mPeer), onAnswer](rtc::PeerConnection::GatheringState state) {
        if (state != rtc::PeerConnection::GatheringState::Complete) {
            return;
        }
        const auto pc = peer.lock();
        const auto description = pc ? pc->localDescription() : std::nullopt;
        if (!description) {
            return;
        }
        const QString sdp = QString::fromStdString(std::string(*description));
        post([self, onAnswer, sdp] {
            if (self) {
                onAnswer(sdp);
            }
        });
    });
    mPeer->onStateChange([self](rtc::PeerConnection::State state) {
        if (state == rtc::PeerConnection::State::Failed || state == rtc::PeerConnection::State::Closed) {
            post([self, state] {
                if (self) {
                    self->finish(state == rtc::PeerConnection::State::Failed ? QStringLiteral("connection failed") : QStringLiteral("phone left"));
                }
            });
        }
    });
    mPeer->onDataChannel([self](std::shared_ptr<rtc::DataChannel> channel) {
        // Callbacks go on here, not after a post, so no early message is missed
        channel->onMessage([self](rtc::message_variant message) {
            if (!std::holds_alternative<std::string>(message)) {
                return;
            }
            const QByteArray json = QByteArray::fromStdString(std::get<std::string>(message));
            post([self, json] {
                if (!self || !self->mEngine) {
                    return;
                }
                QByteArray frame(4, Qt::Uninitialized);
                qToBigEndian(quint32(json.size()), frame.data());
                self->mEngine->write(frame + json);
            });
        });
        channel->onClosed([self] {
            post([self] {
                if (self) {
                    self->finish(QStringLiteral("phone closed the channel"));
                }
            });
        });
        channel->setBufferedAmountLowThreshold(resumeBelow);
        channel->onBufferedAmountLow([self] {
            post([self] {
                if (self && self->mPaused) {
                    self->mPaused = false;
                    self->readEngine();
                }
            });
        });
        post([self, channel] {
            if (self) {
                self->mChannel = channel;
                self->dataChannelOpened();
            }
        });
    });

    // Browsers hide a phone's LAN address behind a random .local name, which libdatachannel only looks up for
    // candidates added on their own. Without it the PC can't send first on the LAN, so a firewall drops the phone.
    static const QRegularExpression localCandidate(QStringLiteral("^a=candidate:(\\S+ \\d+ \\S+ \\d+ )(\\S+\\.local)( [^\\r\\n]*)\\r?\\n"), QRegularExpression::MultilineOption);
    QString sdp = offerSdp;
    QList<QRegularExpressionMatch> hidden;
    for (auto it = localCandidate.globalMatch(sdp); it.hasNext();) {
        hidden.append(it.next());
    }
    sdp.remove(localCandidate);

    try {
        mPeer->setRemoteDescription(rtc::Description(sdp.toStdString(), rtc::Description::Type::Offer));
    } catch (const std::exception& e) {
        finish(QStringLiteral("bad offer: %1").arg(QString::fromUtf8(e.what())));
        return;
    }

    for (const QRegularExpressionMatch& match : hidden) {
        const QString before = match.captured(1);
        const QString name = match.captured(2);
        const QString after = match.captured(3).trimmed();
        QHostInfo::lookupHost(name, this, [this, before, name, after](const QHostInfo& info) {
            for (const QHostAddress& address : info.addresses()) {
                if (address.protocol() != QAbstractSocket::IPv4Protocol && address.protocol() != QAbstractSocket::IPv6Protocol) {
                    continue;
                }
                qInfo("found the phone's local address behind %s", qPrintable(name));
                try {
                    mPeer->addRemoteCandidate(rtc::Candidate(QStringLiteral("candidate:%1%2 %3").arg(before, address.toString(), after).toStdString()));
                } catch (const std::exception& e) {
                    qWarning("could not add the phone's local address: %s", e.what());
                }
                return;
            }
            qInfo("could not find the phone's local address behind %s", qPrintable(name));
        });
    }
}

void Session::dataChannelOpened()
{
    rtc::Candidate local;
    rtc::Candidate remote;
    if (mPeer->getSelectedCandidatePair(&local, &remote)) {
        qInfo("phone connected directly: %s -> %s", std::string(local).c_str(), std::string(remote).c_str());
    } else {
        qInfo("phone connected directly");
    }

    mEngine = new QLocalSocket(this);
    // Bounded, so an unread socket pushes back on the engine
    mEngine->setReadBufferSize(qint64(resumeBelow));
    connect(mEngine, &QLocalSocket::readyRead, this, &Session::readEngine);
    connect(mEngine, &QLocalSocket::disconnected, this, [this] {
        finish(QStringLiteral("engine closed the connection"));
    });
    mEngine->connectToServer(mEngineSocket);
    if (!mEngine->waitForConnected(3000)) {
        finish(QStringLiteral("cannot reach the engine at %1: %2").arg(mEngineSocket, mEngine->errorString()));
    }
}

void Session::readEngine()
{
    if (!mEngine || !mChannel || mFinished || mPaused) {
        return;
    }
    mFromEngine += mEngine->readAll();
    qsizetype at = 0;
    while (mFromEngine.size() - at >= 4) {
        const quint32 length = qFromBigEndian<quint32>(mFromEngine.constData() + at);
        if (mFromEngine.size() - at - 4 < qsizetype(length)) {
            break;
        }
        const std::string json(mFromEngine.constData() + at + 4, length);
        at += 4 + length;
        if (json.size() > mChannel->maxMessageSize()) {
            qWarning("dropped a %zu-byte frame, larger than a data channel message may be", json.size());
            continue;
        }
        try {
            mChannel->send(json);
        } catch (const std::exception& e) {
            finish(QStringLiteral("send failed: %1").arg(QString::fromUtf8(e.what())));
            return;
        }
        if (mChannel->bufferedAmount() > pauseAbove) {
            mPaused = true;
            break;
        }
    }
    mFromEngine.remove(0, at);
}

void Session::finish(const QString& why)
{
    if (mFinished) {
        return;
    }
    mFinished = true;
    qInfo("session ended: %s", qPrintable(why));
    if (mEngine) {
        mEngine->disconnect(this);
        mEngine->abort();
    }
    emit finished();
}
