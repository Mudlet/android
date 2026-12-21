#include "Identity.h"

#include <QDir>
#include <QFile>
#include <QJsonDocument>
#include <QJsonObject>
#include <QRandomGenerator>

#include <openssl/crypto.h>
#include <openssl/evp.h>
#include <openssl/hmac.h>
#include <openssl/pem.h>
#include <openssl/rand.h>
#include <openssl/x509.h>

#include <memory>

namespace {

QByteArray randomBytes(int n)
{
    QByteArray bytes(n, Qt::Uninitialized);
    RAND_bytes(reinterpret_cast<unsigned char*>(bytes.data()), n);
    return bytes;
}

constexpr auto base64url = QByteArray::Base64UrlEncoding | QByteArray::OmitTrailingEquals;

template <typename T, void (*Free)(T*)>
using Owned = std::unique_ptr<T, decltype([](T* p) { Free(p); })>;

} // namespace

QString Identity::load(const QString& dir)
{
    if (!QDir().mkpath(dir)) {
        return QStringLiteral("cannot make %1").arg(dir);
    }
    QFile::setPermissions(dir, QFileDevice::ReadOwner | QFileDevice::WriteOwner | QFileDevice::ExeOwner);
    mCertPath = dir + QStringLiteral("/cert.pem");
    mKeyPath = dir + QStringLiteral("/key.pem");

    QFile file(dir + QStringLiteral("/identity.json"));
    if (file.open(QIODevice::ReadOnly)) {
        const QJsonObject json = QJsonDocument::fromJson(file.readAll()).object();
        mId = json.value(QStringLiteral("id")).toString();
        mSecret = QByteArray::fromBase64(json.value(QStringLiteral("secret")).toString().toLatin1(), base64url);
        file.close();
    }
    if (mId.isEmpty() || mSecret.size() != 32 || !QFile::exists(mCertPath) || !QFile::exists(mKeyPath)) {
        mId = QString::fromLatin1(randomBytes(16).toBase64(base64url));
        mSecret = randomBytes(32);
        if (const QString error = makeCertificate(); !error.isEmpty()) {
            return error;
        }
        if (!file.open(QIODevice::WriteOnly | QIODevice::Truncate)) {
            return QStringLiteral("cannot write %1").arg(file.fileName());
        }
        file.setPermissions(QFileDevice::ReadOwner | QFileDevice::WriteOwner);
        file.write(QJsonDocument(QJsonObject{{QStringLiteral("id"), mId},
                                             {QStringLiteral("secret"), QString::fromLatin1(mSecret.toBase64(base64url))}})
                           .toJson());
    }
    return readFingerprint();
}

QString Identity::makeCertificate()
{
    Owned<EVP_PKEY, EVP_PKEY_free> key(EVP_EC_gen("P-256"));
    Owned<X509, X509_free> cert(X509_new());
    if (!key || !cert) {
        return QStringLiteral("cannot make a key");
    }
    X509_set_version(cert.get(), 2);
    ASN1_INTEGER_set(X509_get_serialNumber(cert.get()), QRandomGenerator::system()->bounded(1, 1 << 30));
    X509_gmtime_adj(X509_getm_notBefore(cert.get()), -24 * 3600);
    X509_gmtime_adj(X509_getm_notAfter(cert.get()), 10L * 365 * 24 * 3600);
    X509_set_pubkey(cert.get(), key.get());
    X509_NAME* name = X509_get_subject_name(cert.get());
    X509_NAME_add_entry_by_txt(name, "CN", MBSTRING_ASC, reinterpret_cast<const unsigned char*>("mudlet-remote"), -1, -1, 0);
    X509_set_issuer_name(cert.get(), name);
    if (X509_sign(cert.get(), key.get(), EVP_sha256()) <= 0) {
        return QStringLiteral("cannot sign the certificate");
    }

    auto write = [](const QString& path, auto writer) {
        FILE* f = fopen(QFile::encodeName(path).constData(), "wb");
        if (!f) {
            return false;
        }
        const bool ok = writer(f) == 1;
        fclose(f);
        QFile::setPermissions(path, QFileDevice::ReadOwner | QFileDevice::WriteOwner);
        return ok;
    };
    if (!write(mKeyPath, [&](FILE* f) { return PEM_write_PrivateKey(f, key.get(), nullptr, nullptr, 0, nullptr, nullptr); })
        || !write(mCertPath, [&](FILE* f) { return PEM_write_X509(f, cert.get()); })) {
        return QStringLiteral("cannot write the certificate");
    }
    return {};
}

QString Identity::readFingerprint()
{
    FILE* f = fopen(QFile::encodeName(mCertPath).constData(), "rb");
    if (!f) {
        return QStringLiteral("cannot read %1").arg(mCertPath);
    }
    Owned<X509, X509_free> cert(PEM_read_X509(f, nullptr, nullptr, nullptr));
    fclose(f);
    unsigned char md[EVP_MAX_MD_SIZE];
    unsigned int len = 0;
    if (!cert || X509_digest(cert.get(), EVP_sha256(), md, &len) != 1) {
        return QStringLiteral("cannot read the certificate");
    }
    mFingerprint = QString::fromLatin1(QByteArray(reinterpret_cast<const char*>(md), int(len)).toHex(':').toUpper());
    return {};
}

bool Identity::verify(const QString& phoneFingerprint, const QString& mac) const
{
    const QByteArray message = phoneFingerprint.toUpper().toLatin1();
    unsigned char out[EVP_MAX_MD_SIZE];
    unsigned int len = 0;
    HMAC(EVP_sha256(), mSecret.constData(), int(mSecret.size()), reinterpret_cast<const unsigned char*>(message.constData()),
         size_t(message.size()), out, &len);
    const QByteArray expected = QByteArray(reinterpret_cast<const char*>(out), int(len)).toHex();
    const QByteArray given = mac.toLower().toLatin1();
    return given.size() == expected.size() && CRYPTO_memcmp(given.constData(), expected.constData(), size_t(given.size())) == 0;
}
