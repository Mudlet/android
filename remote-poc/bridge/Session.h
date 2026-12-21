#pragma once

#include <QByteArray>
#include <QObject>
#include <QStringList>

#include <functional>
#include <memory>

class Identity;
class QLocalSocket;
namespace rtc {
class DataChannel;
class PeerConnection;
} // namespace rtc

// One phone's direct connection: a WebRTC data channel to the phone, joined to a fresh connection to the engine's
// socket. Each data channel message is one protocol frame's JSON, without the length prefix the socket uses.
class Session : public QObject
{
    Q_OBJECT

public:
    Session(const Identity& identity, const QStringList& iceServers, quint16 udpPort, const QString& engineSocket, QObject* parent);
    ~Session() override;

    // Answers the phone's offer; onAnswer gets the answer SDP once ICE gathering has finished
    void start(const QString& offerSdp, std::function<void(QString)> onAnswer);

signals:
    void finished();

private:
    static void post(std::function<void()> fn);
    void dataChannelOpened();
    void readEngine();
    void finish(const QString& why);

    std::shared_ptr<rtc::PeerConnection> mPeer;
    std::shared_ptr<rtc::DataChannel> mChannel;
    QLocalSocket* mEngine = nullptr;
    QString mEngineSocket;
    QByteArray mFromEngine;
    bool mPaused = false;
    bool mFinished = false;
};
