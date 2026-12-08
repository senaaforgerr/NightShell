#include <jni.h>

#include <android/log.h>

#include <cerrno>
#include <chrono>
#include <condition_variable>
#include <cstdint>
#include <cstdlib>
#include <exception>
#include <memory>
#include <mutex>
#include <optional>
#include <string>
#include <thread>

#include "discordpp.h"

#define LOG_TAG "NightShellDiscord"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

struct Snapshot {
    std::string details;
    std::string state;
    std::string largeImage;
    std::string largeText;
    std::string smallImage;
    std::string smallText;
    uint64_t startTimestampSeconds = 0;
};

std::mutex g_mutex;
std::condition_variable g_wake;
std::thread g_worker;
std::unique_ptr<discordpp::Client> g_client;
Snapshot g_pending;
bool g_hasPending = false;
bool g_clearRequested = false;
bool g_stopRequested = false;
bool g_workerRunning = false;

int64_t ElapsedMs(std::chrono::steady_clock::time_point start) {
    return std::chrono::duration_cast<std::chrono::milliseconds>(
               std::chrono::steady_clock::now() - start)
        .count();
}

std::string ToStdString(JNIEnv* env, jstring value) {
    if (value == nullptr) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) return {};
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

uint64_t ParseApplicationId(const std::string& value) {
    if (value.empty()) return 0;
    for (char c : value) {
        if (c < '0' || c > '9') return 0;
    }
    errno = 0;
    char* end = nullptr;
    unsigned long long parsed = std::strtoull(value.c_str(), &end, 10);
    if (errno != 0 || end == nullptr || *end != '\0' || parsed == 0) return 0;
    return static_cast<uint64_t>(parsed);
}

void ApplyPresence(discordpp::Client& client, const Snapshot& snapshot,
                   std::chrono::steady_clock::time_point workerStarted) {
    discordpp::Activity activity;
    activity.SetType(discordpp::ActivityTypes::Playing);
    activity.SetName("NightShell");
    activity.SetDetails(snapshot.details);
    activity.SetState(snapshot.state);

    discordpp::ActivityAssets assets;
    if (!snapshot.largeImage.empty()) assets.SetLargeImage(snapshot.largeImage);
    if (!snapshot.largeText.empty()) assets.SetLargeText(snapshot.largeText);
    if (!snapshot.smallImage.empty()) assets.SetSmallImage(snapshot.smallImage);
    if (!snapshot.smallText.empty()) assets.SetSmallText(snapshot.smallText);
    activity.SetAssets(std::optional<discordpp::ActivityAssets>(std::move(assets)));

    if (snapshot.startTimestampSeconds != 0) {
        discordpp::ActivityTimestamps timestamps;
        timestamps.SetStart(snapshot.startTimestampSeconds);
        activity.SetTimestamps(std::optional<discordpp::ActivityTimestamps>(std::move(timestamps)));
    }

    // The image value is public configuration, not user data, so it is safe to log. This is the
    // fastest way to tell a bad portal key from a client that never fetched the asset.
    LOGI("Presence update: large=%s small=%s", snapshot.largeImage.c_str(),
         snapshot.smallImage.c_str());
    if (snapshot.largeImage.empty()) LOGW("Presence update has no large image");

    client.UpdateRichPresence(std::move(activity), [workerStarted](discordpp::ClientResult result) {
        if (!result.Successful()) {
            LOGE("Rich presence update failed after %lld ms: type=%d code=%d error=%s",
                 static_cast<long long>(ElapsedMs(workerStarted)), static_cast<int>(result.Type()),
                 result.ErrorCode(), result.Error().c_str());
        } else {
            LOGI("Rich presence update accepted after %lld ms",
                 static_cast<long long>(ElapsedMs(workerStarted)));
        }
    });
}

void WorkerMain(uint64_t applicationId) {
    const auto workerStarted = std::chrono::steady_clock::now();
    try {
        discordpp::ClientCreateOptions options;
        auto client = std::make_unique<discordpp::Client>(options);
        client->SetApplicationId(applicationId);
        LOGI("Discord client created in %lld ms",
             static_cast<long long>(ElapsedMs(workerStarted)));
        {
            std::lock_guard<std::mutex> lock(g_mutex);
            g_client = std::move(client);
        }
    } catch (const std::exception& e) {
        LOGE("Cannot create Discord client: %s", e.what());
        std::lock_guard<std::mutex> lock(g_mutex);
        g_workerRunning = false;
        g_wake.notify_all();
        return;
    } catch (...) {
        LOGE("Cannot create Discord client");
        std::lock_guard<std::mutex> lock(g_mutex);
        g_workerRunning = false;
        g_wake.notify_all();
        return;
    }

    for (;;) {
        try {
            discordpp::RunCallbacks();
        } catch (const std::exception& e) {
            LOGE("Discord callbacks failed: %s", e.what());
        } catch (...) {
            LOGE("Discord callbacks failed");
        }

        Snapshot snapshot;
        bool hasUpdate = false;
        bool clear = false;
        {
            std::unique_lock<std::mutex> lock(g_mutex);
            g_wake.wait_for(lock, std::chrono::milliseconds(100), [] {
                return g_stopRequested || g_clearRequested || g_hasPending;
            });
            if (g_stopRequested) break;
            if (g_clearRequested) {
                g_clearRequested = false;
                clear = true;
            }
            if (g_hasPending) {
                snapshot = g_pending;
                g_hasPending = false;
                hasUpdate = true;
            }
        }

        try {
            if (clear) {
                g_client->ClearRichPresence();
                LOGI("Discord presence cleared after %lld ms",
                     static_cast<long long>(ElapsedMs(workerStarted)));
            }
            if (hasUpdate) {
                const auto applyStarted = std::chrono::steady_clock::now();
                ApplyPresence(*g_client, snapshot, workerStarted);
                LOGI("Presence update queued in %lld ms",
                     static_cast<long long>(ElapsedMs(applyStarted)));
            }
        } catch (const std::exception& e) {
            LOGE("Cannot apply Discord presence: %s", e.what());
        } catch (...) {
            LOGE("Cannot apply Discord presence");
        }
    }

    std::unique_ptr<discordpp::Client> client;
    {
        std::lock_guard<std::mutex> lock(g_mutex);
        client = std::move(g_client);
        g_workerRunning = false;
    }
    if (client) {
        try {
            client->ClearRichPresence();
            discordpp::RunCallbacks();
        } catch (...) {
            LOGE("Cannot clear Discord presence on shutdown");
        }
    }
    g_wake.notify_all();
    LOGI("Discord worker stopped after %lld ms",
         static_cast<long long>(ElapsedMs(workerStarted)));
}

}  // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_dev_nightshell_terminal_discord_DiscordPresenceNative_nativeStart(
    JNIEnv* env,
    jobject /* thiz */,
    jstring applicationId,
    jstring details,
    jstring state,
    jstring largeImage,
    jstring largeText,
    jstring smallImage,
    jstring smallText,
    jlong startTimestampSeconds) {
    try {
        const auto startStarted = std::chrono::steady_clock::now();
        const uint64_t parsedId = ParseApplicationId(ToStdString(env, applicationId));
        if (parsedId == 0) return JNI_FALSE;

        Snapshot snapshot;
        snapshot.details = ToStdString(env, details);
        snapshot.state = ToStdString(env, state);
        snapshot.largeImage = ToStdString(env, largeImage);
        snapshot.largeText = ToStdString(env, largeText);
        snapshot.smallImage = ToStdString(env, smallImage);
        snapshot.smallText = ToStdString(env, smallText);
        snapshot.startTimestampSeconds = static_cast<uint64_t>(startTimestampSeconds);

        std::lock_guard<std::mutex> lock(g_mutex);
        if (g_workerRunning) {
            g_pending = std::move(snapshot);
            g_hasPending = true;
            g_clearRequested = false;
            g_wake.notify_one();
            LOGI("Presence update queued to running worker in %lld ms",
                 static_cast<long long>(ElapsedMs(startStarted)));
            return JNI_TRUE;
        }
        if (g_worker.joinable()) {
            // A worker that failed early leaves a finished, joinable thread behind.
            const auto joinStarted = std::chrono::steady_clock::now();
            g_worker.join();
            LOGI("Joined previous Discord worker in %lld ms",
                 static_cast<long long>(ElapsedMs(joinStarted)));
        }

        g_pending = std::move(snapshot);
        g_hasPending = true;
        g_clearRequested = false;
        g_stopRequested = false;
        g_workerRunning = true;
        try {
            g_worker = std::thread(WorkerMain, parsedId);
        } catch (...) {
            g_workerRunning = false;
            return JNI_FALSE;
        }
        LOGI("Discord start request handled in %lld ms",
             static_cast<long long>(ElapsedMs(startStarted)));
        return JNI_TRUE;
    } catch (...) {
        LOGE("Cannot start Discord presence");
        return JNI_FALSE;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_dev_nightshell_terminal_discord_DiscordPresenceNative_nativeUpdate(
    JNIEnv* env,
    jobject /* thiz */,
    jstring details,
    jstring state,
    jstring largeImage,
    jstring largeText,
    jstring smallImage,
    jstring smallText,
    jlong startTimestampSeconds) {
    try {
        Snapshot snapshot;
        snapshot.details = ToStdString(env, details);
        snapshot.state = ToStdString(env, state);
        snapshot.largeImage = ToStdString(env, largeImage);
        snapshot.largeText = ToStdString(env, largeText);
        snapshot.smallImage = ToStdString(env, smallImage);
        snapshot.smallText = ToStdString(env, smallText);
        snapshot.startTimestampSeconds = static_cast<uint64_t>(startTimestampSeconds);

        std::lock_guard<std::mutex> lock(g_mutex);
        if (!g_workerRunning) return;
        g_pending = std::move(snapshot);
        g_hasPending = true;
        g_clearRequested = false;
        g_wake.notify_one();
    } catch (...) {
        LOGE("Cannot queue Discord presence update");
    }
}

extern "C" JNIEXPORT void JNICALL
Java_dev_nightshell_terminal_discord_DiscordPresenceNative_nativeClear(
    JNIEnv* /* env */,
    jobject /* thiz */) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_workerRunning) return;
    g_hasPending = false;
    g_clearRequested = true;
    g_wake.notify_one();
}

extern "C" JNIEXPORT void JNICALL
Java_dev_nightshell_terminal_discord_DiscordPresenceNative_nativeStop(
    JNIEnv* /* env */,
    jobject /* thiz */) {
    std::thread worker;
    {
        std::lock_guard<std::mutex> lock(g_mutex);
        if (!g_workerRunning && !g_worker.joinable()) return;
        if (g_workerRunning) {
            g_stopRequested = true;
            g_hasPending = false;
            g_clearRequested = false;
            g_wake.notify_all();
        }
        worker = std::move(g_worker);
    }
    if (worker.joinable()) {
        const auto joinStarted = std::chrono::steady_clock::now();
        try {
            worker.join();
            LOGI("Discord worker joined in %lld ms",
                 static_cast<long long>(ElapsedMs(joinStarted)));
        } catch (...) {
            LOGE("Cannot join Discord worker");
            if (worker.joinable()) worker.detach();
        }
    }
}
