#pragma once

#include <QByteArray>
#include <QString>

// The PC's lasting identity for pairing: an id the introducing server routes by, a secret only paired phones know,
// and a DTLS certificate whose fingerprint the phone pins
class Identity
{
public:
    // Loads the identity from dir, making it on the first run; empty error on success
    QString load(const QString& dir);

    QString id() const { return mId; }
    QString certificatePath() const { return mCertPath; }
    QString keyPath() const { return mKeyPath; }
    // "AA:BB:..." as an SDP a=fingerprint:sha-256 line writes it
    QString fingerprint() const { return mFingerprint; }
    QByteArray secret() const { return mSecret; }

    // True when mac is the hex HMAC-SHA256, keyed with the secret, of the phone's DTLS fingerprint
    bool verify(const QString& phoneFingerprint, const QString& mac) const;

private:
    QString makeCertificate();
    QString readFingerprint();

    QString mId;
    QByteArray mSecret;
    QString mCertPath;
    QString mKeyPath;
    QString mFingerprint;
};
