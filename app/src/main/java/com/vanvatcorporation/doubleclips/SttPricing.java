package com.vanvatcorporation.doubleclips;

/**
 * What a speech-to-text job costs, in credits, for the preview next to the Generate button. Same rule as the service
 * (it measures the audio itself and prices it; this is only the estimate shown before sending): at least
 * {@code minBilledSeconds}, per audio minute, a surcharge for auto-detecting the language, a multiplier for word timestamps,
 * and an estimate for translating.
 */
public final class SttPricing {
    private SttPricing() {}

    public static double estimate(double seconds, double creditsPerAudioMinute, double minBilledSeconds, double autoDetectSurcharge,
                                  double wordTimestampsMultiplier, boolean autoDetect, boolean words,
                                  double translateCreditsPerAudioMinute, boolean translate) {
        double billed = Math.max(minBilledSeconds, Math.ceil(Math.max(0, seconds)));
        double speech = billed / 60.0 * creditsPerAudioMinute * (words ? Math.max(1, wordTimestampsMultiplier) : 1);
        if (autoDetect) speech += autoDetectSurcharge;
        double translation = translate ? Math.max(0, seconds) / 60.0 * translateCreditsPerAudioMinute : 0;
        return speech + translation;
    }
}
