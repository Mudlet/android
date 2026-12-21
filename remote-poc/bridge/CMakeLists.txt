cmake_minimum_required(VERSION 3.22)
project(mudlet_remote_bridge LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

find_package(Qt6 6.5 REQUIRED COMPONENTS Core Network)
find_package(OpenSSL REQUIRED)
qt_standard_project_setup()

include(FetchContent)
# Data channels only: no media, so no libsrtp
set(NO_MEDIA ON CACHE BOOL "" FORCE)
set(NO_EXAMPLES ON CACHE BOOL "" FORCE)
set(NO_TESTS ON CACHE BOOL "" FORCE)
FetchContent_Declare(libdatachannel
    GIT_REPOSITORY https://github.com/paullouisageneau/libdatachannel.git
    GIT_TAG v0.23.2
    GIT_SHALLOW ON
    GIT_SUBMODULES deps/plog deps/usrsctp deps/libjuice)
FetchContent_Declare(qrcodegen
    GIT_REPOSITORY https://github.com/nayuki/QR-Code-generator.git
    GIT_TAG v1.8.0
    GIT_SHALLOW ON)
# qrcodegen has no CMakeLists.txt, so this only fetches it
FetchContent_MakeAvailable(libdatachannel qrcodegen)

qt_add_executable(mudlet-remote-bridge main.cpp Identity.cpp Identity.h Session.cpp Session.h
    ${qrcodegen_SOURCE_DIR}/cpp/qrcodegen.cpp)
target_include_directories(mudlet-remote-bridge PRIVATE ${qrcodegen_SOURCE_DIR}/cpp)
target_link_libraries(mudlet-remote-bridge PRIVATE Qt6::Core Qt6::Network LibDataChannel::LibDataChannelStatic
    OpenSSL::SSL OpenSSL::Crypto)
