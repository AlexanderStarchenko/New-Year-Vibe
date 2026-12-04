#include "sound_win32.hpp"

#include <algorithm>
#include <cmath>
#include <cstring>

namespace nyv {

namespace {

constexpr DWORD kSampleRate = 22050;
constexpr WORD kChannels = 1;
constexpr WORD kBitsPerSample = 16;
constexpr double kTwoPi = 6.28318530717958647692;

WAVEFORMATEX makePcmFormat() {
    WAVEFORMATEX wfx = {};
    wfx.wFormatTag = WAVE_FORMAT_PCM;
    wfx.nChannels = kChannels;
    wfx.nSamplesPerSec = kSampleRate;
    wfx.wBitsPerSample = kBitsPerSample;
    wfx.nBlockAlign = static_cast<WORD>((kChannels * kBitsPerSample) / 8);
    wfx.nAvgBytesPerSec = kSampleRate * wfx.nBlockAlign;
    wfx.cbSize = 0;
    return wfx;
}

// Deterministic fast PRNG for reproducible cozy procedural audio
struct FastRng {
    uint32_t state = 0x12345678u;

    uint32_t nextU32() {
        uint32_t x = state;
        x ^= x << 13;
        x ^= x >> 17;
        x ^= x << 5;
        state = x;
        return x;
    }

    float nextFloat01() {
        return static_cast<float>(nextU32() & 0x00FFFFFFu) / static_cast<float>(0x01000000u);
    }

    float nextSigned() {
        return nextFloat01() * 2.0f - 1.0f;
    }
};

int16_t floatToPcm16(float v) {
    float clamped = std::clamp(v, -1.0f, 1.0f);
    return static_cast<int16_t>(clamped * 32767.0f);
}

} // namespace

SoundEngine::~SoundEngine() {
    shutdown();
}

DWORD SoundEngine::toWaveOutVolume(int volumePercent) {
    int clamped = std::clamp(volumePercent, 0, 100);
    DWORD v16 = static_cast<DWORD>((clamped * 0xFFFF) / 100);
    return (v16 & 0xFFFFu) | ((v16 & 0xFFFFu) << 16);
}

void SoundEngine::ensureFireplaceSynthesized() {
    if (!fireplacePcm_.empty()) return;

    // 4.0 seconds seamless loop at 22050 Hz
    const size_t totalSamples = kSampleRate * 4;
    const size_t fadeSamples = 1102; // ~50 ms crossfade
    std::vector<float> buf(totalSamples + fadeSamples, 0.0f);

    FastRng rng{0x9E3779B9u};

    // 1. Warm low-frequency hearth rumble + gentle ember air
    float lp1 = 0.0f;
    float lp2 = 0.0f;
    float midLp = 0.0f;

    for (size_t i = 0; i < buf.size(); ++i) {
        double t = static_cast<double>(i) / static_cast<double>(kSampleRate);
        float white = rng.nextSigned();

        lp1 = lp1 * 0.962f + white * 0.038f;
        lp2 = lp2 * 0.935f + lp1 * 0.065f;
        midLp = midLp * 0.840f + white * 0.160f;
        float flameAir = midLp - lp1;

        float breath = 0.74f + 0.14f * static_cast<float>(std::sin(kTwoPi * 0.50 * t))
                             + 0.08f * static_cast<float>(std::sin(kTwoPi * 1.25 * t))
                             + 0.04f * static_cast<float>(std::sin(kTwoPi * 0.25 * t));
        float flameMod = 0.65f + 0.35f * static_cast<float>(std::sin(kTwoPi * 0.75 * t + 1.1));

        buf[i] = lp2 * 2.85f * breath + flameAir * 0.095f * flameMod;
    }

    // 2. Dry crisp wood crackle ticks (pure short filtered noise bursts, zero high sine ringing)
    float prevTickNoise = 0.0f;
    for (int c = 0; c < 52; ++c) {
        size_t startIdx = static_cast<size_t>(rng.nextFloat01() * static_cast<float>(totalSamples - 400));
        float amp = 0.05f + 0.19f * std::pow(rng.nextFloat01(), 2.1f);
        float decaySec = (0.45f + rng.nextFloat01() * 1.15f) * 0.001f;
        size_t len = static_cast<size_t>(decaySec * static_cast<float>(kSampleRate) * 5.0f);
        len = std::max<size_t>(18, std::min<size_t>(len, 180));

        for (size_t j = 0; j < len && (startIdx + j) < buf.size(); ++j) {
            float jt = static_cast<float>(j) / static_cast<float>(kSampleRate);
            float env = std::exp(-jt / decaySec);
            float n = rng.nextSigned();
            float crisp = (n - prevTickNoise) * 0.62f;
            prevTickNoise = n;
            buf[startIdx + j] += crisp * amp * env;
        }
    }

    // 3. Occasional soft warm woody log pops (95-190 Hz damped impulse)
    for (int p = 0; p < 14; ++p) {
        size_t startIdx = static_cast<size_t>(rng.nextFloat01() * static_cast<float>(totalSamples - 500));
        float amp = 0.07f + 0.11f * rng.nextFloat01();
        float lowFreq = 95.0f + rng.nextFloat01() * 95.0f;
        float decaySec = (2.2f + rng.nextFloat01() * 2.0f) * 0.001f;
        size_t len = std::min<size_t>(320, static_cast<size_t>(decaySec * static_cast<float>(kSampleRate) * 4.0f));

        for (size_t j = 0; j < len && (startIdx + j) < buf.size(); ++j) {
            float jt = static_cast<float>(j) / static_cast<float>(kSampleRate);
            float env = std::exp(-jt / decaySec);
            float thump = std::sin(static_cast<float>(kTwoPi) * lowFreq * jt) * 0.65f + rng.nextSigned() * 0.35f;
            buf[startIdx + j] += thump * amp * env;
        }
    }

    // 4. Crossfade tail into head for click-free loop
    for (size_t i = 0; i < fadeSamples; ++i) {
        float alpha = static_cast<float>(i) / static_cast<float>(fadeSamples);
        buf[i] = buf[i] * alpha + buf[totalSamples + i] * (1.0f - alpha);
    }

    fireplacePcm_.resize(totalSamples);
    for (size_t i = 0; i < totalSamples; ++i) {
        fireplacePcm_[i] = floatToPcm16(buf[i] * 0.72f);
    }
}

void SoundEngine::ensureBellsSynthesized() {
    if (!bellsPcm_.empty()) return;

    // 1.45 seconds cheerful sleigh bell jingle
    const size_t totalSamples = static_cast<size_t>(kSampleRate * 1.45);
    std::vector<float> buf(totalSamples, 0.0f);

    struct BellHit {
        float timeSec;
        float baseFreq;
        float gain;
        float durationSec;
    };

    const BellHit hits[] = {
        {0.00f, 2637.0f, 0.24f, 0.22f}, // E7
        {0.03f, 3136.0f, 0.20f, 0.20f}, // G7
        {0.18f, 2793.8f, 0.23f, 0.22f}, // F7
        {0.21f, 3322.4f, 0.19f, 0.20f}, // G#7
        {0.37f, 2637.0f, 0.26f, 0.28f}, // E7
        {0.40f, 3520.0f, 0.22f, 0.28f}, // A7
        {0.66f, 2960.0f, 0.22f, 0.22f}, // F#7
        {0.69f, 3520.0f, 0.18f, 0.22f}, // A7
        {0.85f, 2637.0f, 0.25f, 0.35f}, // E7
        {0.88f, 3136.0f, 0.22f, 0.36f}, // G7
        {0.91f, 3951.1f, 0.18f, 0.38f}, // B7
    };

    // Metallic jingle bell partial ratios
    const float partialRatio[] = {1.0f, 1.47f, 2.09f, 2.56f, 3.12f};
    const float partialAmp[]   = {1.0f, 0.55f, 0.38f, 0.22f, 0.14f};
    const float partialDecay[] = {1.0f, 1.35f, 1.75f, 2.20f, 2.80f};

    FastRng rng{0xA5A55A5Au};

    for (const auto& hit : hits) {
        size_t startIdx = static_cast<size_t>(hit.timeSec * static_cast<float>(kSampleRate));
        size_t durSamples = static_cast<size_t>(hit.durationSec * 2.2f * static_cast<float>(kSampleRate));

        for (size_t j = 0; j < durSamples && (startIdx + j) < totalSamples; ++j) {
            float t = static_cast<float>(j) / static_cast<float>(kSampleRate);
            float attack = std::min(1.0f, t / 0.0025f);
            float sum = 0.0f;

            for (int p = 0; p < 5; ++p) {
                float f = hit.baseFreq * partialRatio[p];
                if (f >= static_cast<float>(kSampleRate) * 0.45f) continue;
                float env = std::exp(-t / (hit.durationSec / partialDecay[p]));
                sum += std::sin(static_cast<float>(kTwoPi) * f * t) * partialAmp[p] * env;
            }

            // Tiny metallic shimmer noise in the first 15ms
            float shimmerEnv = std::exp(-t / 0.012f);
            float shimmer = rng.nextSigned() * 0.12f * shimmerEnv;

            buf[startIdx + j] += (sum * 0.42f + shimmer) * hit.gain * attack;
        }
    }

    // Soft fade-out on the last 30ms
    const size_t tailFade = 660;
    for (size_t i = 0; i < tailFade && i < totalSamples; ++i) {
        float k = static_cast<float>(i) / static_cast<float>(tailFade);
        buf[totalSamples - 1 - i] *= k;
    }

    bellsPcm_.resize(totalSamples);
    for (size_t i = 0; i < totalSamples; ++i) {
        bellsPcm_[i] = floatToPcm16(buf[i]);
    }
}

void SoundEngine::stopFireplace() {
    if (fireplaceOut_) {
        waveOutReset(fireplaceOut_);
        if (fireplacePrepared_) {
            waveOutUnprepareHeader(fireplaceOut_, &fireplaceHdr_, sizeof(WAVEHDR));
            fireplacePrepared_ = false;
        }
        waveOutClose(fireplaceOut_);
        fireplaceOut_ = nullptr;
    }
    std::memset(&fireplaceHdr_, 0, sizeof(fireplaceHdr_));
    fireplacePlaying_ = false;
    lastFireplaceVol_ = -1;
}

void SoundEngine::stopBells() {
    if (bellsOut_) {
        waveOutReset(bellsOut_);
        if (bellsPrepared_) {
            waveOutUnprepareHeader(bellsOut_, &bellsHdr_, sizeof(WAVEHDR));
            bellsPrepared_ = false;
        }
        waveOutClose(bellsOut_);
        bellsOut_ = nullptr;
    }
    std::memset(&bellsHdr_, 0, sizeof(bellsHdr_));
}

void SoundEngine::update(bool fireplaceEnabled, bool paused, int volumePercent) {
    int clampedVol = std::clamp(volumePercent, 0, 100);
    if (paused || clampedVol == 0) {
        stopBells();
    } else if (bellsOut_) {
        waveOutSetVolume(bellsOut_, toWaveOutVolume(clampedVol));
    }

    bool shouldPlay = fireplaceEnabled && !paused && clampedVol > 0;

    if (!shouldPlay) {
        if (fireplacePlaying_ || fireplaceOut_) {
            stopFireplace();
        }
        return;
    }

    if (fireplacePlaying_ && fireplaceOut_) {
        if (clampedVol != lastFireplaceVol_) {
            waveOutSetVolume(fireplaceOut_, toWaveOutVolume(clampedVol));
            lastFireplaceVol_ = clampedVol;
        }
        return;
    }

    ensureFireplaceSynthesized();
    if (fireplacePcm_.empty()) return;

    WAVEFORMATEX wfx = makePcmFormat();
    if (waveOutOpen(&fireplaceOut_, WAVE_MAPPER, &wfx, 0, 0, CALLBACK_NULL) != MMSYSERR_NOERROR) {
        fireplaceOut_ = nullptr;
        return;
    }

    std::memset(&fireplaceHdr_, 0, sizeof(fireplaceHdr_));
    fireplaceHdr_.lpData = reinterpret_cast<LPSTR>(fireplacePcm_.data());
    fireplaceHdr_.dwBufferLength = static_cast<DWORD>(fireplacePcm_.size() * sizeof(int16_t));
    fireplaceHdr_.dwFlags = WHDR_BEGINLOOP | WHDR_ENDLOOP;
    fireplaceHdr_.dwLoops = 0xFFFFFFFFu;

    if (waveOutPrepareHeader(fireplaceOut_, &fireplaceHdr_, sizeof(WAVEHDR)) != MMSYSERR_NOERROR) {
        stopFireplace();
        return;
    }
    fireplacePrepared_ = true;

    waveOutSetVolume(fireplaceOut_, toWaveOutVolume(clampedVol));
    lastFireplaceVol_ = clampedVol;

    if (waveOutWrite(fireplaceOut_, &fireplaceHdr_, sizeof(WAVEHDR)) != MMSYSERR_NOERROR) {
        stopFireplace();
        return;
    }
    fireplacePlaying_ = true;
}

void SoundEngine::playSleighBells(int volumePercent) {
    int clampedVol = std::clamp(volumePercent, 0, 100);
    if (clampedVol <= 0) return;

    stopBells();
    ensureBellsSynthesized();
    if (bellsPcm_.empty()) return;

    WAVEFORMATEX wfx = makePcmFormat();
    if (waveOutOpen(&bellsOut_, WAVE_MAPPER, &wfx, 0, 0, CALLBACK_NULL) != MMSYSERR_NOERROR) {
        bellsOut_ = nullptr;
        return;
    }

    std::memset(&bellsHdr_, 0, sizeof(bellsHdr_));
    bellsHdr_.lpData = reinterpret_cast<LPSTR>(bellsPcm_.data());
    bellsHdr_.dwBufferLength = static_cast<DWORD>(bellsPcm_.size() * sizeof(int16_t));

    if (waveOutPrepareHeader(bellsOut_, &bellsHdr_, sizeof(WAVEHDR)) != MMSYSERR_NOERROR) {
        stopBells();
        return;
    }
    bellsPrepared_ = true;

    waveOutSetVolume(bellsOut_, toWaveOutVolume(clampedVol));

    if (waveOutWrite(bellsOut_, &bellsHdr_, sizeof(WAVEHDR)) != MMSYSERR_NOERROR) {
        stopBells();
        return;
    }
}

void SoundEngine::poll() {
    if (bellsOut_ && bellsPrepared_ && (bellsHdr_.dwFlags & WHDR_DONE) != 0) {
        stopBells();
    }
}

void SoundEngine::shutdown() {
    stopFireplace();
    stopBells();
}

} // namespace nyv
