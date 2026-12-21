// libmudletrtc: libdatachannel's peer connections, data channels and WebSockets for the UI process, behind
// org.mudlet.android.protocol.NativeRtc, through which the app reaches Mudlet on a PC (docs/protocol.md, "Playing
// through Mudlet on a PC"). The Kotlin side holds the logic; this only carries calls and events across.

#include <jni.h>

#include <rtc/rtc.hpp>

#include <memory>
#include <mutex>
#include <string>
#include <vector>

#ifdef __ANDROID__
#include <android/log.h>
#endif

namespace {

JavaVM* gVm = nullptr;

// libdatachannel calls back on threads of its own, attached here for as long as each lives: detaching after each call
// would make the JVM set up and tear down a thread object for every message
JNIEnv* threadEnv()
{
    struct Attached
    {
        JNIEnv* env = nullptr;
        ~Attached()
        {
            if (env) {
                gVm->DetachCurrentThread();
            }
        }
    };
    thread_local Attached attached;
    JNIEnv* env = nullptr;
    if (gVm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) == JNI_OK) {
        return env;
    }
#ifdef __ANDROID__
    if (gVm->AttachCurrentThread(&env, nullptr) != JNI_OK) {
#else
    if (gVm->AttachCurrentThread(reinterpret_cast<void**>(&env), nullptr) != JNI_OK) {
#endif
        return nullptr;
    }
    attached.env = env;
    return env;
}

// NewStringUTF takes modified UTF-8, which writes a character outside the BMP, such as an emoji in the game's text,
// as two surrogates; standard UTF-8 has it as four bytes, which CheckJNI aborts on. So both ways go through UTF-16.
jstring toJava(JNIEnv* env, const std::string& text)
{
    std::u16string out;
    out.reserve(text.size());
    for (size_t i = 0; i < text.size();) {
        const auto c = static_cast<unsigned char>(text[i]);
        char32_t cp = 0xFFFD;
        size_t n = 1;
        if (c < 0x80) {
            cp = c;
        } else if ((c >> 5) == 0x6 && i + 1 < text.size()) {
            cp = ((c & 0x1F) << 6) | (text[i + 1] & 0x3F);
            n = 2;
        } else if ((c >> 4) == 0xE && i + 2 < text.size()) {
            cp = ((c & 0x0F) << 12) | ((text[i + 1] & 0x3F) << 6) | (text[i + 2] & 0x3F);
            n = 3;
        } else if ((c >> 3) == 0x1E && i + 3 < text.size()) {
            cp = ((c & 0x07) << 18) | ((text[i + 1] & 0x3F) << 12) | ((text[i + 2] & 0x3F) << 6) | (text[i + 3] & 0x3F);
            n = 4;
        }
        i += n;
        if (cp >= 0x10000) {
            cp -= 0x10000;
            out.push_back(static_cast<char16_t>(0xD800 + (cp >> 10)));
            out.push_back(static_cast<char16_t>(0xDC00 + (cp & 0x3FF)));
        } else {
            out.push_back(static_cast<char16_t>(cp));
        }
    }
    return env->NewString(reinterpret_cast<const jchar*>(out.data()), static_cast<jsize>(out.size()));
}

std::string fromJava(JNIEnv* env, jstring text)
{
    std::string out;
    if (!text) {
        return out;
    }
    const jsize length = env->GetStringLength(text);
    const jchar* chars = env->GetStringChars(text, nullptr);
    out.reserve(static_cast<size_t>(length));
    for (jsize i = 0; i < length; ++i) {
        char32_t cp = chars[i];
        if (cp >= 0xD800 && cp < 0xDC00 && i + 1 < length && chars[i + 1] >= 0xDC00 && chars[i + 1] < 0xE000) {
            cp = 0x10000 + ((cp - 0xD800) << 10) + (chars[++i] - 0xDC00);
        } else if (cp >= 0xD800 && cp < 0xE000) {
            cp = 0xFFFD;
        }
        if (cp < 0x80) {
            out += static_cast<char>(cp);
        } else if (cp < 0x800) {
            out += static_cast<char>(0xC0 | (cp >> 6));
            out += static_cast<char>(0x80 | (cp & 0x3F));
        } else if (cp < 0x10000) {
            out += static_cast<char>(0xE0 | (cp >> 12));
            out += static_cast<char>(0x80 | ((cp >> 6) & 0x3F));
            out += static_cast<char>(0x80 | (cp & 0x3F));
        } else {
            out += static_cast<char>(0xF0 | (cp >> 18));
            out += static_cast<char>(0x80 | ((cp >> 12) & 0x3F));
            out += static_cast<char>(0x80 | ((cp >> 6) & 0x3F));
            out += static_cast<char>(0x80 | (cp & 0x3F));
        }
    }
    env->ReleaseStringChars(text, chars);
    return out;
}

void throwIo(JNIEnv* env, const std::exception& e)
{
    if (jclass io = env->FindClass("java/io/IOException")) {
        env->ThrowNew(io, e.what());
    }
}

// The Kotlin object a peer's or socket's events go to (PeerEvents, SocketEvents), called by method name and
// signature, which consumer-rules.pro keeps. Nothing is called once closed, so no event reaches a connection the
// Kotlin side has let go.
class Events
{
public:
    Events(JNIEnv* env, jobject object)
    : mObject(env->NewGlobalRef(object))
    {
    }
    ~Events()
    {
        if (JNIEnv* env = threadEnv()) {
            env->DeleteGlobalRef(mObject);
        }
    }

    void close()
    {
        const std::lock_guard lock(mMutex);
        mClosed = true;
    }

    void call(const char* name)
    {
        callWith(name, "()V", [](JNIEnv* env, jobject object, jmethodID method) {
            env->CallVoidMethod(object, method);
        });
    }
    void call(const char* name, const std::string& text)
    {
        callWith(name, "(Ljava/lang/String;)V", [&text](JNIEnv* env, jobject object, jmethodID method) {
            jstring value = toJava(env, text);
            env->CallVoidMethod(object, method, value);
        });
    }
    void call(const char* name, bool value)
    {
        callWith(name, "(Z)V", [value](JNIEnv* env, jobject object, jmethodID method) {
            env->CallVoidMethod(object, method, static_cast<jboolean>(value));
        });
    }
    // onClosed, at most once, whether the channel or the whole connection closed first
    void closed()
    {
        {
            const std::lock_guard lock(mMutex);
            if (mToldClosed) {
                return;
            }
            mToldClosed = true;
        }
        call("onClosed");
    }

private:
    template <typename F>
    void callWith(const char* name, const char* signature, F&& invoke)
    {
        // Recursive, as a call into Kotlin may come back here on this thread
        const std::lock_guard lock(mMutex);
        JNIEnv* env = threadEnv();
        if (mClosed || !env) {
            return;
        }
        // An attached thread's local references last until it detaches, so each call frees its own
        if (env->PushLocalFrame(8) != JNI_OK) {
            return;
        }
        jclass type = env->GetObjectClass(mObject);
        if (jmethodID method = env->GetMethodID(type, name, signature)) {
            invoke(env, mObject, method);
        }
        if (env->ExceptionCheck()) {
            env->ExceptionDescribe();
            env->ExceptionClear();
        }
        env->PopLocalFrame(nullptr);
    }

    std::recursive_mutex mMutex;
    jobject mObject;
    bool mClosed = false;
    bool mToldClosed = false;
};

struct Peer
{
    std::shared_ptr<rtc::PeerConnection> connection;
    std::shared_ptr<rtc::DataChannel> channel;
    std::shared_ptr<Events> events;
};

struct Socket
{
    std::shared_ptr<rtc::WebSocket> socket;
    std::shared_ptr<Events> events;
};

Peer* peerOf(jlong handle)
{
    return reinterpret_cast<Peer*>(static_cast<intptr_t>(handle));
}

Socket* socketOf(jlong handle)
{
    return reinterpret_cast<Socket*>(static_cast<intptr_t>(handle));
}

const char* typeName(rtc::Candidate::Type type)
{
    switch (type) {
    case rtc::Candidate::Type::Host:
        return "host";
    case rtc::Candidate::Type::ServerReflexive:
        return "srflx";
    case rtc::Candidate::Type::PeerReflexive:
        return "prflx";
    case rtc::Candidate::Type::Relayed:
        return "relay";
    default:
        return "unknown";
    }
}

} // namespace

extern "C" {

JNIEXPORT jint JNI_OnLoad(JavaVM* vm, void*)
{
    gVm = vm;
#ifdef __ANDROID__
    rtc::InitLogger(rtc::LogLevel::Warning, [](rtc::LogLevel level, const std::string& message) {
        __android_log_write(level <= rtc::LogLevel::Error ? ANDROID_LOG_ERROR : ANDROID_LOG_WARN, "mudletrtc", message.c_str());
    });
#else
    rtc::InitLogger(rtc::LogLevel::Warning);
#endif
    return JNI_VERSION_1_6;
}

JNIEXPORT jlong JNICALL Java_org_mudlet_android_protocol_NativeRtc_peerOffer(JNIEnv* env, jclass, jobjectArray iceServers, jstring label, jobject events)
{
    auto peer = std::make_unique<Peer>();
    peer->events = std::make_shared<Events>(env, events);
    try {
        rtc::Configuration config;
        // Else making the channel starts gathering, which could finish before the callback below is set
        config.disableAutoNegotiation = true;
        for (jsize i = 0, n = env->GetArrayLength(iceServers); i < n; ++i) {
            auto server = static_cast<jstring>(env->GetObjectArrayElement(iceServers, i));
            config.iceServers.emplace_back(fromJava(env, server));
            env->DeleteLocalRef(server);
        }
        peer->connection = std::make_shared<rtc::PeerConnection>(config);
        const std::shared_ptr<Events> told = peer->events;
        const std::weak_ptr<rtc::PeerConnection> weak = peer->connection;
        peer->connection->onGatheringStateChange([told, weak](rtc::PeerConnection::GatheringState state) {
            if (state != rtc::PeerConnection::GatheringState::Complete) {
                return;
            }
            const auto connection = weak.lock();
            if (const auto description = connection ? connection->localDescription() : std::nullopt) {
                told->call("onGathered", std::string(*description));
            }
        });
        peer->connection->onStateChange([told](rtc::PeerConnection::State state) {
            switch (state) {
            case rtc::PeerConnection::State::Disconnected:
                told->call("onDisconnected", true);
                break;
            case rtc::PeerConnection::State::Connected:
                told->call("onDisconnected", false);
                break;
            case rtc::PeerConnection::State::Failed:
            case rtc::PeerConnection::State::Closed:
                told->closed();
                break;
            default:
                break;
            }
        });
        peer->channel = peer->connection->createDataChannel(fromJava(env, label));
        peer->channel->onOpen([told]() {
            told->call("onOpen");
        });
        peer->channel->onMessage([told](rtc::message_variant message) {
            if (const auto* text = std::get_if<std::string>(&message)) {
                told->call("onMessage", *text);
            }
        });
        peer->channel->onClosed([told]() {
            told->closed();
        });
        peer->connection->setLocalDescription();
    } catch (const std::exception& e) {
        peer->events->close();
        throwIo(env, e);
        return 0;
    }
    return static_cast<jlong>(reinterpret_cast<intptr_t>(peer.release()));
}

JNIEXPORT jstring JNICALL Java_org_mudlet_android_protocol_NativeRtc_peerLocalDescription(JNIEnv* env, jclass, jlong handle)
{
    const auto description = peerOf(handle)->connection->localDescription();
    return description ? toJava(env, std::string(*description)) : nullptr;
}

JNIEXPORT void JNICALL Java_org_mudlet_android_protocol_NativeRtc_peerAnswer(JNIEnv* env, jclass, jlong handle, jstring sdp)
{
    try {
        peerOf(handle)->connection->setRemoteDescription(rtc::Description(fromJava(env, sdp), rtc::Description::Type::Answer));
    } catch (const std::exception& e) {
        throwIo(env, e);
    }
}

JNIEXPORT jboolean JNICALL Java_org_mudlet_android_protocol_NativeRtc_peerSend(JNIEnv* env, jclass, jlong handle, jstring text)
{
    const auto& channel = peerOf(handle)->channel;
    try {
        return channel->isOpen() && channel->send(fromJava(env, text));
    } catch (const std::exception&) {
        // Closed meanwhile, or a message larger than the PC takes
        return false;
    }
}

JNIEXPORT jstring JNICALL Java_org_mudlet_android_protocol_NativeRtc_peerPath(JNIEnv* env, jclass, jlong handle)
{
    rtc::Candidate local;
    rtc::Candidate remote;
    if (!peerOf(handle)->connection->getSelectedCandidatePair(&local, &remote)) {
        return toJava(env, std::string());
    }
    return toJava(env, std::string(typeName(local.type())) + " " + typeName(remote.type()));
}

JNIEXPORT void JNICALL Java_org_mudlet_android_protocol_NativeRtc_peerClose(JNIEnv*, jclass, jlong handle)
{
    std::unique_ptr<Peer> peer(peerOf(handle));
    peer->events->close();
    peer->channel->resetCallbacks();
    peer->connection->resetCallbacks();
    peer->channel->close();
    peer->connection->close();
}

JNIEXPORT jlong JNICALL Java_org_mudlet_android_protocol_NativeRtc_socketOpen(JNIEnv* env, jclass, jstring url, jstring caFile, jobject events)
{
    auto socket = std::make_unique<Socket>();
    socket->events = std::make_shared<Events>(env, events);
    try {
        rtc::WebSocket::Configuration config;
        if (caFile) {
            config.caCertificatePemFile = fromJava(env, caFile);
        }
        socket->socket = std::make_shared<rtc::WebSocket>(config);
        const std::shared_ptr<Events> told = socket->events;
        socket->socket->onOpen([told]() {
            told->call("onOpen");
        });
        socket->socket->onMessage([told](rtc::message_variant message) {
            if (const auto* text = std::get_if<std::string>(&message)) {
                told->call("onMessage", *text);
            }
        });
        socket->socket->onClosed([told]() {
            told->call("onClosed");
        });
        socket->socket->onError([told](const std::string& error) {
            told->call("onError", error);
        });
        socket->socket->open(fromJava(env, url));
    } catch (const std::exception& e) {
        socket->events->close();
        throwIo(env, e);
        return 0;
    }
    return static_cast<jlong>(reinterpret_cast<intptr_t>(socket.release()));
}

JNIEXPORT jboolean JNICALL Java_org_mudlet_android_protocol_NativeRtc_socketSend(JNIEnv* env, jclass, jlong handle, jstring text)
{
    try {
        return socketOf(handle)->socket->send(fromJava(env, text));
    } catch (const std::exception&) {
        return false;
    }
}

JNIEXPORT void JNICALL Java_org_mudlet_android_protocol_NativeRtc_socketClose(JNIEnv*, jclass, jlong handle)
{
    std::unique_ptr<Socket> socket(socketOf(handle));
    socket->events->close();
    socket->socket->resetCallbacks();
    socket->socket->close();
}

} // extern "C"
