# Android Auto GAL 6.0 on Creta Electric

This review targets SU2IEV India firmware 260902. GAL is the projection protocol. This does not update the phone app. Only the existing matching receiver is eligible. The public example defaults to GAL 1.6. Use the [companion HMG-API branch](https://github.com/sirishant/HMG-API/tree/review/creta-gal6) for the profile selector. Other builds with similar version numbers can lack that API.

## What changed

1. [Profile source](projection-tbt/tools/gal6/profile.S) and [generator](projection-tbt/tools/gal6/generate.py) extend the existing 48ee793a turn-by-turn recipe. Requesting 6.0 alone leaves media compatibility unresolved. The new profile accepts optional timing data without applying it, uses playback audio without acknowledgements and retains video acknowledgements. Pairing, input restrictions, camera priority and audio formats stay with the factory stack. No receiver file is replaced.
2. [Tbt](projection-tbt/src/hmgapi/mods/tbt/Tbt.java) checks the library digest once per instance. With the option off it requests the ordinary recipes excluding this profile. If the selection API is missing it leaves the receiver alone. Switching profiles requires Apply and restart. There is no automatic downgrade after a failed connection.
3. Navigation message 0x8008 travels separately from turn steps. [EnergyForecast](projection-tbt/src/hmgapi/mods/tbt/EnergyForecast.java) accepts complete messages within the callback's 600-byte limit. It extracts numeric estimates and discards opaque fields. [AaTurns](projection-tbt/src/hmgapi/mods/tbt/AaTurns.java) handles forecasts arriving before their route, revisions, cancellation and missing data. Treat the estimates as experimental. The distance bar uses two mapped navigation callbacks.
4. This branch includes follow-on turn formatting and cluster work from the Creta fork. It does not include the separate ccNC EV screen, manufacturer's binaries, recordings, or a signed installer.

## Reproduce off car

Use JDK 17 and an Android SDK. Build the companion SDK with `bash build.sh runtime sdk` in its checkout. Set `HMGAPI_SDK` to its absolute `out/sdk` directory. Run from this repository.

```sh
sh projection-tbt/tools/gal6/test.sh
sh projection-tbt/test.sh SU2IEV.IND.0000.V103.001.260902 su2iev_in
```

With LLVM tools on PATH and a locally held matching library, run `sh projection-tbt/tools/gal6/test.sh "$RECEIVER"`. The generator compares its output byte for byte before the SDK applies the recipe to simulated memory. The checks include relocation, changed verification ranges, write failure and branch reach. Keep the input library private.

## Vehicle evidence and remaining checks

An earlier Creta build requested 6.0, logged a peer reporting 6.2 and connected wirelessly. The receiver logged 16 kHz mono and 48 kHz stereo playback and a two-stop forecast. In a later sample, 74 distinct one-stop forecasts arrived, including nine before their matching state. These observations do not establish 6.2 feature support, wired operation, or performance of this review build.

While parked, compare both profiles after restart. Check wired and wireless separately, media after guidance, microphone, calls, touch, reconnect, route change and cancellation. If audio or projection fails, turn off Android Auto 6.0 and restart. A Maps incident alert that ignored taps remains unexplained. Touch events in receiver logs alone cannot prove delivery to Maps. Report profile, firmware, transport and outcomes without sharing logs or trip details.
