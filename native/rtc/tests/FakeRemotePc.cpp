// A stand-in for Mudlet on a PC letting a phone play through it (Mudlet/Mudlet#13425's TRemoteAccess), with the
// introducing server in the same process, for :protocol's RemoteNativeJvmTest. As Mudlet does, it answers only an
// offer whose mac proves the pairing's secret, answers with the one certificate the pairing names, takes one data
// channel, the newest phone's in place of the one before, and speaks the part of the engine protocol the tests use on
// it, for one profile: hello with what the phone missed, lines, send, ping, and error for anything else.
//
// Usage: fake-remote-pc [--offline | --no-path | --tls <file>]
// With --tls the introducing server speaks wss with a certificate for 127.0.0.1 that <file> is written to vouch for.
// Prints "PAIRING <json>", the pairing link's JSON, then one line for each thing a test waits for. Reads commands on
// stdin: "line <text>" (the game sends a line), "drop" (the connection is lost; the engine keeps its lines), "quit".

#include <rtc/rtc.hpp>

#include <openssl/crypto.h>
#include <openssl/err.h>
#include <openssl/evp.h>
#include <openssl/hmac.h>
#include <openssl/pem.h>
#include <openssl/rand.h>
#include <openssl/x509.h>
#include <openssl/x509v3.h>

#include <unistd.h>

#include <algorithm>
#include <cctype>
#include <cstdio>
#include <fstream>
#include <iostream>
#include <memory>
#include <mutex>
#include <optional>
#include <sstream>
#include <string>
#include <vector>

namespace {

// Recursive, as closing a channel tells its onClosed at once, on the same thread
std::recursive_mutex gMutex;

void say(const std::string& line)
{
    std::printf("%s\n", line.c_str());
    std::fflush(stdout);
}

std::string base64url(const unsigned char* data, size_t n)
{
    static const char* alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
    std::string out;
    for (size_t i = 0; i < n; i += 3) {
        const unsigned v = (data[i] << 16) | (i + 1 < n ? data[i + 1] << 8 : 0) | (i + 2 < n ? data[i + 2] : 0);
        out += alphabet[(v >> 18) & 63];
        out += alphabet[(v >> 12) & 63];
        if (i + 1 < n) {
            out += alphabet[(v >> 6) & 63];
        }
        if (i + 2 < n) {
            out += alphabet[v & 63];
        }
    }
    return out;
}

std::string hex(const unsigned char* data, size_t n, bool colons)
{
    const char* digits = colons ? "0123456789ABCDEF" : "0123456789abcdef";
    std::string out;
    for (size_t i = 0; i < n; ++i) {
        if (colons && i) {
            out += ':';
        }
        out += digits[data[i] >> 4];
        out += digits[data[i] & 15];
    }
    return out;
}

std::string jsonText(const std::string& text)
{
    std::string out = "\"";
    for (const char c : text) {
        switch (c) {
        case '"':
            out += "\\\"";
            break;
        case '\\':
            out += "\\\\";
            break;
        case '\n':
            out += "\\n";
            break;
        case '\r':
            out += "\\r";
            break;
        default:
            if (static_cast<unsigned char>(c) < 0x20) {
                char buf[8];
                std::snprintf(buf, sizeof buf, "\\u%04x", c);
                out += buf;
            } else {
                out += c;
            }
        }
    }
    return out + "\"";
}

// Enough of JSON for the flat objects the phone and the introducer send: a string or number member by name
std::optional<std::string> stringMember(const std::string& json, const std::string& key)
{
    const std::string marker = "\"" + key + "\":";
    size_t at = json.find(marker);
    if (at == std::string::npos) {
        return std::nullopt;
    }
    at += marker.size();
    while (at < json.size() && json[at] == ' ') {
        ++at;
    }
    if (at >= json.size() || json[at] != '"') {
        return std::nullopt;
    }
    std::string out;
    for (++at; at < json.size() && json[at] != '"'; ++at) {
        if (json[at] != '\\' || at + 1 >= json.size()) {
            out += json[at];
            continue;
        }
        const char e = json[++at];
        if (e == 'n') {
            out += '\n';
        } else if (e == 'r') {
            out += '\r';
        } else if (e == 't') {
            out += '\t';
        } else if (e == 'u' && at + 4 < json.size()) {
            // org.json escapes controls and a few BMP ranges (U+0080 to U+009F, U+2000 to U+20FF) this way, no surrogates
            const unsigned cp = static_cast<unsigned>(std::stoi(json.substr(at + 1, 4), nullptr, 16));
            at += 4;
            if (cp < 0x80) {
                out += static_cast<char>(cp);
            } else if (cp < 0x800) {
                out += static_cast<char>(0xC0 | (cp >> 6));
                out += static_cast<char>(0x80 | (cp & 0x3F));
            } else {
                out += static_cast<char>(0xE0 | (cp >> 12));
                out += static_cast<char>(0x80 | ((cp >> 6) & 0x3F));
                out += static_cast<char>(0x80 | (cp & 0x3F));
            }
        } else {
            out += e;
        }
    }
    return out;
}

std::optional<long long> numberMember(const std::string& json, const std::string& key)
{
    const std::string marker = "\"" + key + "\":";
    const size_t at = json.find(marker);
    if (at == std::string::npos) {
        return std::nullopt;
    }
    try {
        return std::stoll(json.substr(at + marker.size()));
    } catch (const std::exception&) {
        return std::nullopt;
    }
}

struct Identity
{
    std::string id;
    std::vector<unsigned char> secret;
    std::string certificatePem;
    std::string keyPem;
    std::string fingerprint;
};

Identity makeIdentity()
{
    Identity identity;
    unsigned char id[16];
    RAND_bytes(id, sizeof id);
    identity.id = base64url(id, sizeof id);
    identity.secret.resize(32);
    RAND_bytes(identity.secret.data(), 32);

    EVP_PKEY* key = EVP_EC_gen("P-256");
    X509* cert = X509_new();
    X509_set_version(cert, 2);
    ASN1_INTEGER_set(X509_get_serialNumber(cert), 1);
    X509_gmtime_adj(X509_getm_notBefore(cert), -3600);
    X509_gmtime_adj(X509_getm_notAfter(cert), 3600 * 24);
    X509_set_pubkey(cert, key);
    X509_NAME* name = X509_get_subject_name(cert);
    X509_NAME_add_entry_by_txt(name, "CN", MBSTRING_ASC, reinterpret_cast<const unsigned char*>("fake-remote-pc"), -1, -1, 0);
    X509_set_issuer_name(cert, name);
    X509_EXTENSION* names = X509V3_EXT_conf_nid(nullptr, nullptr, NID_subject_alt_name, "IP:127.0.0.1");
    X509_add_ext(cert, names, -1);
    X509_EXTENSION_free(names);
    X509_sign(cert, key, EVP_sha256());

    auto pem = [](auto write) {
        BIO* bio = BIO_new(BIO_s_mem());
        write(bio);
        char* data = nullptr;
        const long n = BIO_get_mem_data(bio, &data);
        std::string out(data, static_cast<size_t>(n));
        BIO_free(bio);
        return out;
    };
    identity.keyPem = pem([key](BIO* bio) {
        PEM_write_bio_PrivateKey(bio, key, nullptr, nullptr, 0, nullptr, nullptr);
    });
    identity.certificatePem = pem([cert](BIO* bio) {
        PEM_write_bio_X509(bio, cert);
    });
    unsigned char md[EVP_MAX_MD_SIZE];
    unsigned int n = 0;
    X509_digest(cert, EVP_sha256(), md, &n);
    identity.fingerprint = hex(md, n, true);
    X509_free(cert);
    EVP_PKEY_free(key);
    return identity;
}

bool verify(const Identity& identity, const std::string& phoneFingerprint, const std::string& mac)
{
    unsigned char out[EVP_MAX_MD_SIZE];
    unsigned int n = 0;
    HMAC(EVP_sha256(), identity.secret.data(), static_cast<int>(identity.secret.size()), reinterpret_cast<const unsigned char*>(phoneFingerprint.data()), phoneFingerprint.size(), out, &n);
    const std::string expected = hex(out, n, false);
    return mac.size() == expected.size() && CRYPTO_memcmp(mac.data(), expected.data(), mac.size()) == 0;
}

std::string withoutCandidates(const std::string& sdp)
{
    std::istringstream in(sdp);
    std::string out;
    std::string line;
    while (std::getline(in, line)) {
        if (line.rfind("a=candidate:", 0) != 0) {
            out += line + "\n";
        }
    }
    return out;
}

// The profile's engine as the phone reaches it: its lines outlive each connection, as Mudlet's TRemoteEngine's do
class Engine
{
public:
    void attach(std::shared_ptr<rtc::DataChannel> channel)
    {
        mChannel = std::move(channel);
        mGreeted = false;
    }
    void detach() { mChannel.reset(); }
    bool serves(const std::shared_ptr<rtc::DataChannel>& channel) const { return channel && channel == mChannel; }

    void receive(const std::string& json)
    {
        const std::string type = stringMember(json, "t").value_or("");
        if (type == "hello" ? numberMember(json, "v").value_or(0) != 54 : !mGreeted) {
            send(R"({"t":"error","message":"expected hello with v=54"})");
            mChannel->close();
            return;
        }
        if (type == "hello") {
            greet(json);
        } else if (type == "send") {
            say("SEND " + stringMember(json, "text").value_or(""));
            addLine("You said: " + stringMember(json, "text").value_or(""));
        } else if (type == "ping") {
            send("{\"t\":\"pong\",\"id\":" + std::to_string(numberMember(json, "id").value_or(0)) + "}");
        } else {
            const auto id = numberMember(json, "id");
            send("{\"t\":\"error\",\"message\":" + jsonText("unknown type " + type) + (id ? ",\"re\":" + std::to_string(*id) : std::string()) + "}");
        }
    }

    void addLine(const std::string& text)
    {
        mLines.push_back(text);
        if (mGreeted) {
            send(lineFrame(static_cast<long long>(mLines.size()), false));
        }
    }

private:
    void greet(const std::string& hello)
    {
        const bool same = stringMember(hello, "instance").value_or("") == mInstance;
        const long long last = same ? std::clamp(numberMember(hello, "lastSeq").value_or(0), 0LL, static_cast<long long>(mLines.size())) : 0;
        say("HELLO " + std::string(same ? "same" : "new") + " lastSeq=" + std::to_string(last));
        mGreeted = true;
        send("{\"t\":\"hello\",\"v\":54,\"pid\":" + std::to_string(getpid()) + ",\"instance\":" + jsonText(mInstance) + "}");
        for (long long seq = last + 1; seq <= static_cast<long long>(mLines.size()); ++seq) {
            send(lineFrame(seq, true));
        }
        send(R"({"t":"status","key":"connection","value":"connected"})");
        send("{\"t\":\"synced\",\"seq\":" + std::to_string(mLines.size()) + "}");
    }

    std::string lineFrame(long long seq, bool replay) const
    {
        return "{\"t\":\"line\",\"seq\":" + std::to_string(seq) + ",\"text\":" + jsonText(mLines[static_cast<size_t>(seq - 1)]) + ",\"runs\":[],\"prompt\":false,\"time\":0"
               + (replay ? ",\"replay\":true" : "") + "}";
    }

    void send(const std::string& json)
    {
        if (mChannel && mChannel->isOpen()) {
            mChannel->send(json);
        }
    }

    std::string mInstance = "fake-" + std::to_string(getpid());
    std::vector<std::string> mLines{"Welcome to the fake game."};
    std::shared_ptr<rtc::DataChannel> mChannel;
    bool mGreeted = false;
};

} // namespace

int main(int argc, char* argv[])
{
    const std::string mode = argc > 1 ? argv[1] : "";
    rtc::InitLogger(rtc::LogLevel::Warning);
    const Identity identity = makeIdentity();
    Engine engine;
    // The phone's connection; one that has not opened its channel yet; and those before, which are let go only as the
    // process ends, as libdatachannel waits for a running callback, which may itself wait for gMutex
    std::shared_ptr<rtc::PeerConnection> peer;
    std::shared_ptr<rtc::PeerConnection> pending;
    std::vector<std::shared_ptr<rtc::PeerConnection>> retired;
    std::vector<std::shared_ptr<rtc::DataChannel>> channels;
    std::vector<std::shared_ptr<rtc::WebSocket>> clients;

    rtc::WebSocketServer::Configuration config;
    config.port = 0;
    config.bindAddress = "127.0.0.1";
    const bool tls = mode == "--tls" && argc > 2;
    if (tls) {
        std::ofstream(argv[2]) << identity.certificatePem;
        config.enableTls = true;
        config.certificatePemFile = identity.certificatePem;
        config.keyPemFile = identity.keyPem;
    }
    rtc::WebSocketServer server(config);
    server.onClient([&](std::shared_ptr<rtc::WebSocket> client) {
        const std::weak_ptr<rtc::WebSocket> weakClient = client;
        client->onMessage([&, weakClient](rtc::message_variant message) {
            const auto* text = std::get_if<std::string>(&message);
            const auto phone = weakClient.lock();
            if (!text || !phone) {
                return;
            }
            const std::lock_guard lock(gMutex);
            if (stringMember(*text, "t").value_or("") != "offer") {
                return;
            }
            if (mode == "--offline" || stringMember(*text, "id").value_or("") != identity.id) {
                say("REFUSED pc-offline");
                phone->send(R"({"t":"error","reason":"pc-offline"})");
                return;
            }
            const std::string offer = stringMember(*text, "sdp").value_or("");
            std::string phoneFingerprint;
            try {
                const auto fingerprint = rtc::Description(offer, rtc::Description::Type::Offer).fingerprint();
                phoneFingerprint = fingerprint ? fingerprint->value : "";
            } catch (const std::exception&) {
            }
            for (char& c : phoneFingerprint) {
                c = static_cast<char>(std::toupper(static_cast<unsigned char>(c)));
            }
            if (phoneFingerprint.empty() || !verify(identity, phoneFingerprint, stringMember(*text, "mac").value_or(""))) {
                say("REFUSED not-paired");
                phone->send(R"({"t":"error","reason":"not-paired"})");
                return;
            }
            rtc::Configuration rtcConfig;
            rtcConfig.certificatePemFile = identity.certificatePem;
            rtcConfig.keyPemFile = identity.keyPem;
            if (pending) {
                pending->close();
                retired.push_back(std::move(pending));
            }
            pending = std::make_shared<rtc::PeerConnection>(rtcConfig);
            // Reading the certificate's PEM to its end leaves an error in OpenSSL's queue for this thread, which the next
            // TLS read on it, the introducing server's with --tls, would take for its own and close the socket
            ERR_clear_error();
            const std::weak_ptr<rtc::PeerConnection> weakPeer = pending;
            pending->onGatheringStateChange([weakPeer, weakClient, mode](rtc::PeerConnection::GatheringState state) {
                const auto pc = weakPeer.lock();
                const auto socket = weakClient.lock();
                if (state != rtc::PeerConnection::GatheringState::Complete || !pc || !socket) {
                    return;
                }
                std::string answer(*pc->localDescription());
                if (mode == "--no-path") {
                    answer = withoutCandidates(answer);
                }
                socket->send("{\"t\":\"answer\",\"sdp\":" + jsonText(answer) + "}");
            });
            pending->onDataChannel([&, weakPeer](std::shared_ptr<rtc::DataChannel> channel) {
                const std::lock_guard lock(gMutex);
                if (!pending || weakPeer.lock() != pending) {
                    return;
                }
                if (peer) {
                    engine.detach();
                    peer->close();
                    retired.push_back(std::move(peer));
                }
                peer = std::move(pending);
                channels.push_back(channel);
                const std::weak_ptr<rtc::DataChannel> weakChannel = channel;
                channel->onMessage([&engine, weakChannel](rtc::message_variant message) {
                    const std::lock_guard lock(gMutex);
                    if (const auto* json = std::get_if<std::string>(&message); json && engine.serves(weakChannel.lock())) {
                        engine.receive(*json);
                    }
                });
                channel->onClosed([&engine, weakChannel]() {
                    const std::lock_guard lock(gMutex);
                    if (engine.serves(weakChannel.lock())) {
                        engine.detach();
                        say("CLOSED");
                    }
                });
                engine.attach(channel);
                say("OPEN");
            });
            pending->setRemoteDescription(rtc::Description(mode == "--no-path" ? withoutCandidates(offer) : offer, rtc::Description::Type::Offer));
        });
        const std::lock_guard lock(gMutex);
        clients.push_back(std::move(client));
    });

    say("PAIRING {\"s\":\"" + std::string(tls ? "wss" : "ws") + "://127.0.0.1:" + std::to_string(server.port()) + "/ws\",\"id\":" + jsonText(identity.id) + ",\"fp\":" + jsonText(identity.fingerprint)
        + ",\"k\":" + jsonText(base64url(identity.secret.data(), identity.secret.size())) + "}");

    std::string command;
    while (std::getline(std::cin, command) && command != "quit") {
        const std::lock_guard lock(gMutex);
        if (command.rfind("line ", 0) == 0) {
            engine.addLine(command.substr(5));
        } else if (command == "drop" && peer) {
            // As the phone's network going: the connection ends, the engine and its lines stay
            engine.detach();
            peer->close();
            retired.push_back(std::move(peer));
            say("DROPPED");
        }
    }
    {
        const std::lock_guard lock(gMutex);
        engine.detach();
        if (peer) {
            peer->close();
        }
    }
    server.stop();
    return 0;
}
