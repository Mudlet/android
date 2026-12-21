# libmudletrtc, the UI process's WebRTC for playing through Mudlet on a PC (docs/protocol.md, "Playing through Mudlet on
# a PC"): libdatachannel, data channels and WebSockets only, under a JNI layer (MudletRtc.cpp). scripts/build-rtc.sh
# fetches libdatachannel and builds this for an Android ABI, or with HOST=1 for the JVM tests, with the fake PC they
# connect to.
cmake_minimum_required(VERSION 3.22)
project(mudletrtc LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(LIBDATACHANNEL_SOURCE_DIR "" CACHE PATH "libdatachannel's source, as scripts/build-rtc.sh fetches it")
option(MUDLETRTC_FAKE_PC "Also build the fake PC the JVM tests connect to" OFF)
if(NOT EXISTS "${LIBDATACHANNEL_SOURCE_DIR}/CMakeLists.txt")
  message(FATAL_ERROR "Set LIBDATACHANNEL_SOURCE_DIR to libdatachannel's source (scripts/build-rtc.sh)")
endif()

# On Android, the OpenSSL that scripts/build-openssl.sh builds for Qt and the APK already carries: its libraries have
# a suffix FindOpenSSL does not look for, so build-rtc.sh names them (OPENSSL_SSL_LIBRARY, OPENSSL_CRYPTO_LIBRARY)
find_package(OpenSSL 3.0 REQUIRED)

# Normal variables in a block, so that libdatachannel's options stay its own
block(SCOPE_FOR VARIABLES)
  set(BUILD_SHARED_LIBS OFF)
  # Data channels only: no media, so no libsrtp
  set(NO_MEDIA ON)
  set(NO_EXAMPLES ON)
  set(NO_TESTS ON)
  set(CMAKE_POSITION_INDEPENDENT_CODE ON)
  add_subdirectory(${LIBDATACHANNEL_SOURCE_DIR} libdatachannel EXCLUDE_FROM_ALL)
endblock()

add_library(mudletrtc SHARED MudletRtc.cpp)
target_link_libraries(mudletrtc PRIVATE LibDataChannel::LibDataChannelStatic)
if(ANDROID)
  target_link_libraries(mudletrtc PRIVATE log)
  # Only the JNI entry points: the static libdatachannel and its dependencies stay inside
  target_link_options(mudletrtc PRIVATE -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384)
else()
  find_package(JNI REQUIRED)
  target_include_directories(mudletrtc PRIVATE ${JNI_INCLUDE_DIRS})
endif()

if(MUDLETRTC_FAKE_PC)
  add_executable(fake-remote-pc tests/FakeRemotePc.cpp)
  target_link_libraries(fake-remote-pc PRIVATE LibDataChannel::LibDataChannelStatic OpenSSL::Crypto)
endif()
