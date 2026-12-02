#include "native_error.h"

#include <mutex>

namespace aimbuddy {

namespace {
std::mutex g_errorMutex;
std::string g_error;
}  // namespace

void clearNativeError() {
    std::lock_guard<std::mutex> lock(g_errorMutex);
    g_error.clear();
}

void appendNativeError(const std::string& message) {
    if (message.empty()) {
        return;
    }
    std::lock_guard<std::mutex> lock(g_errorMutex);
    if (!g_error.empty()) {
        g_error += "; ";
    }
    g_error += message;
}

const std::string& nativeError() { return g_error; }

}  // namespace aimbuddy
