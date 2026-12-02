#pragma once

#include <string>

namespace aimbuddy {

/// Collects why native code refused to do something, so the app can write it to a file. Android logs
/// from another app cannot be read without root, and a model that will not load has to be explained
/// somewhere the player (and their terminal) can see it.
void clearNativeError();
void appendNativeError(const std::string& message);
const std::string& nativeError();

}  // namespace aimbuddy
