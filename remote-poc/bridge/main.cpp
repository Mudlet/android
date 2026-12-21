#include "Identity.h"
#include "Session.h"

#include <QCommandLineParser>
#include <QCoreApplication>
#include <QJsonDocument>
#include <QJsonObject>
#include <QPointer>
#include <QRegularExpression>
#include <QSocketNotifier>
#include <QStandardPaths>
#include <QTimer>

#include <qrcodegen.hpp>
#include <rtc/rtc.hpp>

#include <csignal>
#include <cstdio>
#include <unistd.h>

namespace {

int gQuitPipe[2] = {-1, -1};

// SIGTERM and SIGINT end the event loop, so the phone's channel is closed rather than left to time out
void quitOnSignals(QCoreApplication& app)
{
    if (pipe(gQuitPipe) != 0) {
        return;
    }
    auto* notifier = new QSocketNotifier(gQuitPipe[0], QSocketNotifier::Read, &app);
    QObject::connect(notifier, &QSocketNotifier::activated, &app, [] {
        QCoreApplication::quit();
    });
    for (const int sig : {SIGTERM, SIGINT}) {
        std::signal(sig, [](int) {
            const char byte = 1;
            [[maybe_unused]] const auto written = ::write(gQuitPipe[1], &byte, 1);
        });
    }
}

void printQr(const QString& text)
{
    const auto qr = qrcodegen::QrCode::encodeText(text.toUtf8().constData(), qrcodegen::QrCode::Ecc::LOW);
    const int border = 2;
    // Light modules are drawn, so the code reads dark-on-light in a dark terminal
    for (int y = -border; y < qr.getSize() + border; y += 2) {
        std::string row;
        for (int x = -border; x < qr.getSize() + border; ++x) {
            const bool top = qr.getModule(x, y);
            const bool bottom = qr.getModule(x, y + 1);
            row += top ? (bottom ? " " : "▄") : (bottom ? "▀" : "█");
        }
        std::printf("%s\n", row.c_str());
    }
    std::fflush(stdout);
}

QString fingerprintOf(const QString& sdp)
{
    static const QRegularExpression line(QStringLiteral("a=fingerprint:sha-256 ([0-9A-Fa-f:]+)"));
    return line.match(sdp).captured(1).toUpper();
}

class Bridge : public QObject
{
public:
    Bridge(const Identity& identity, QString signalUrl, QStringList iceServers, quint16 udpPort, QString engineSocket)
    : mIdentity(identity)
    , mSignalUrl(std::move(signalUrl))
    , mIceServers(std::move(iceServers))
    , mUdpPort(udpPort)
    , mEngineSocket(std::move(engineSocket))
    {
        connectSignal();
    }

private:
    void connectSignal()
    {
        mSignal = std::make_shared<rtc::WebSocket>();
        const QPointer<Bridge> self(this);
        auto post = [self](std::function<void(Bridge*)> fn) {
            QMetaObject::invokeMethod(
                    qApp,
                    [self, fn] {
                        if (self) {
                            fn(self);
                        }
                    },
                    Qt::QueuedConnection);
        };
        mSignal->onOpen([post] {
            post([](Bridge* b) {
                b->sendSignal({{QStringLiteral("t"), QStringLiteral("register")}, {QStringLiteral("id"), b->mIdentity.id()}});
            });
        });
        mSignal->onClosed([post] {
            post([](Bridge* b) {
                b->retrySignal();
            });
        });
        mSignal->onError([](const std::string& error) {
            qWarning("introducing server: %s", error.c_str());
        });
        mSignal->onMessage([post](rtc::message_variant message) {
            if (!std::holds_alternative<std::string>(message)) {
                return;
            }
            const QJsonObject msg = QJsonDocument::fromJson(QByteArray::fromStdString(std::get<std::string>(message))).object();
            post([msg](Bridge* b) {
                b->handleSignal(msg);
            });
        });
        try {
            mSignal->open(mSignalUrl.toStdString());
        } catch (const std::exception& e) {
            qWarning("introducing server %s: %s", qPrintable(mSignalUrl), e.what());
            retrySignal();
        }
    }

    void retrySignal()
    {
        if (mRetrying) {
            return;
        }
        mRetrying = true;
        qInfo("introducing server unreachable, retrying in 3 s");
        QTimer::singleShot(3000, this, [this] {
            mRetrying = false;
            connectSignal();
        });
    }

    void sendSignal(const QJsonObject& msg)
    {
        if (mSignal && mSignal->isOpen()) {
            mSignal->send(QJsonDocument(msg).toJson(QJsonDocument::Compact).toStdString());
        }
    }

    void handleSignal(const QJsonObject& msg)
    {
        const QString type = msg.value(QStringLiteral("t")).toString();
        if (type == QStringLiteral("registered")) {
            qInfo("registered with the introducing server; waiting for the phone");
            return;
        }
        if (type != QStringLiteral("offer")) {
            return;
        }
        const QString sid = msg.value(QStringLiteral("sid")).toString();
        const QString sdp = msg.value(QStringLiteral("sdp")).toString();
        const QString phoneFingerprint = fingerprintOf(sdp);
        if (phoneFingerprint.isEmpty() || !mIdentity.verify(phoneFingerprint, msg.value(QStringLiteral("mac")).toString())) {
            qWarning("refused an offer that was not from a paired phone");
            sendSignal({{QStringLiteral("t"), QStringLiteral("reject")}, {QStringLiteral("sid"), sid}, {QStringLiteral("reason"), QStringLiteral("not-paired")}});
            return;
        }
        qInfo("paired phone asked to connect");
        // One phone at a time, as the engine takes one UI per socket
        delete mSession;
        mSession = new Session(mIdentity, mIceServers, mUdpPort, mEngineSocket, this);
        connect(mSession, &Session::finished, this, [this, session = mSession] {
            session->deleteLater();
            if (mSession == session) {
                mSession = nullptr;
            }
        });
        mSession->start(sdp, [this, sid](const QString& answer) {
            sendSignal({{QStringLiteral("t"), QStringLiteral("answer")}, {QStringLiteral("sid"), sid}, {QStringLiteral("sdp"), answer}});
        });
    }

    const Identity& mIdentity;
    QString mSignalUrl;
    QStringList mIceServers;
    quint16 mUdpPort = 0;
    QString mEngineSocket;
    std::shared_ptr<rtc::WebSocket> mSignal;
    QPointer<Session> mSession;
    bool mRetrying = false;
};

} // namespace

int main(int argc, char* argv[])
{
    QCoreApplication app(argc, argv);
    QCoreApplication::setApplicationName(QStringLiteral("mudlet-remote-bridge"));

    QCommandLineParser parser;
    parser.addHelpOption();
    parser.addOption({QStringLiteral("engine-socket"), QStringLiteral("The engine host's socket"), QStringLiteral("path")});
    parser.addOption({QStringLiteral("server"), QStringLiteral("The introducing server, e.g. http://192.168.1.5:8765"), QStringLiteral("url")});
    parser.addOption({QStringLiteral("phone-server"), QStringLiteral("The introducing server's address as the phone reaches it, if not --server"), QStringLiteral("url")});
    parser.addOption({QStringLiteral("stun"), QStringLiteral("A STUN server, repeatable; \"none\" for none"), QStringLiteral("url")});
    parser.addOption({QStringLiteral("udp-port"), QStringLiteral("One UDP port for phones to connect to, to open in a firewall; any port if unset"), QStringLiteral("port")});
    parser.addOption({QStringLiteral("state"), QStringLiteral("Where the PC's identity is kept"), QStringLiteral("dir")});
    parser.process(app);

    const QString engineSocket = parser.value(QStringLiteral("engine-socket"));
    QString server = parser.value(QStringLiteral("server"));
    if (engineSocket.isEmpty() || server.isEmpty()) {
        parser.showHelp(2);
    }
    QString phoneServer = parser.value(QStringLiteral("phone-server"));
    if (phoneServer.isEmpty()) {
        phoneServer = server;
    }
    const auto signalUrlOf = [](QString url) {
        while (url.endsWith(QLatin1Char('/'))) {
            url.chop(1);
        }
        return url.replace(QRegularExpression(QStringLiteral("^http")), QStringLiteral("ws")) + QStringLiteral("/ws");
    };
    const QString signalUrl = signalUrlOf(server);
    while (phoneServer.endsWith(QLatin1Char('/'))) {
        phoneServer.chop(1);
    }

    QStringList iceServers = parser.values(QStringLiteral("stun"));
    if (iceServers.isEmpty()) {
        iceServers = {QStringLiteral("stun:stun.l.google.com:19302"), QStringLiteral("stun:stun1.l.google.com:19302")};
    }
    iceServers.removeAll(QStringLiteral("none"));

    QString stateDir = parser.value(QStringLiteral("state"));
    if (stateDir.isEmpty()) {
        stateDir = QStandardPaths::writableLocation(QStandardPaths::AppDataLocation);
    }
    Identity identity;
    if (const QString error = identity.load(stateDir); !error.isEmpty()) {
        qCritical("%s", qPrintable(error));
        return 1;
    }

    rtc::InitLogger(rtc::LogLevel::Warning);

    const QJsonObject pairing{{QStringLiteral("s"), signalUrlOf(phoneServer)},
                              {QStringLiteral("id"), identity.id()},
                              {QStringLiteral("fp"), identity.fingerprint()},
                              {QStringLiteral("k"), QString::fromLatin1(identity.secret().toBase64(QByteArray::Base64UrlEncoding | QByteArray::OmitTrailingEquals))}};
    const QString pairingUrl =
            phoneServer + QStringLiteral("/#") + QString::fromLatin1(QJsonDocument(pairing).toJson(QJsonDocument::Compact).toBase64(QByteArray::Base64UrlEncoding | QByteArray::OmitTrailingEquals));
    std::printf("Scan to pair this PC with your phone:\n\n");
    printQr(pairingUrl);
    std::printf("\n%s\n\n", qPrintable(pairingUrl));
    std::fflush(stdout);

    quitOnSignals(app);
    int result = 0;
    {
        Bridge bridge(identity, signalUrl, iceServers, static_cast<quint16>(parser.value(QStringLiteral("udp-port")).toUInt()), engineSocket);
        result = app.exec();
    }
    // Lets the closes just made reach the phone before the process goes
    rtc::Cleanup().wait_for(std::chrono::seconds(2));
    return result;
}
