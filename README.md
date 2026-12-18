# Smart Video Dub

Android app that dubs a video into another language and **keeps every dubbed line locked to the original timeline**.
The dub is mixed with the original audio (original ducks while the dub speaks), and the video stream is copied
untouched into a new MP4.

## Get the APK (GitHub)

1. Create a new GitHub repository and upload the **contents of this folder** (the `.github` folder must be at the repo root).
2. Open the **Actions** tab → **Build APK** → wait for the green check (first run takes about 6–10 minutes).
   The workflow uses `actions/checkout@v6`, `actions/setup-java@v5`, `android-actions/setup-android@v4` (with the Android 34
   platform and build-tools installed explicitly) and `actions/upload-artifact@v7`.
3. Open the finished run → **Artifacts** → download **SmartVideoDub-apk** → unzip → install `SmartVideoDub-debug.apk`
   (allow "install unknown apps" on the phone).

Tag a commit like `v1.0.0` and the workflow also attaches both APKs to a GitHub Release.

Local build: `./gradlew assembleDebug` (JDK 17 + Android SDK 34) or open the folder in Android Studio.
Output: `app/build/outputs/apk/debug/app-debug.apk`. Requires Android 8.0 (API 26) or newer.

## How it works

| Step | Offline (free, downloaded) | Online (free tier / API key) |
|------|----------------------------|-------------------------------|
| Hear speech | Vosk small models (13 languages) | Whisper API: Groq free tier or OpenAI (all languages incl. Bengali) |
| Translate | Google ML Kit language packs | Any OpenAI-compatible chat model: Groq, Gemini, OpenAI. It is told the seconds available per line |
| Speak | Voices of the phone's text-to-speech engine (pitch/pace for emotions) | Gemini voices (free tier, emotion prompts) or any OpenAI-compatible `/audio/speech` (gpt-4o voices take emotion instructions) |

Free keys: Groq `console.groq.com/keys`, Gemini `aistudio.google.com/apikey`. Keys stay on the phone (app-private storage).

### Voice settings (separate screen)

Open **Voice settings** from the home screen, the editor or Settings. It holds everything about the dubbing voice:

* **Voice engine**: Android system voices (offline), Gemini voices (free tier) or any OpenAI-compatible voice.
* **Who speaks**: *Auto* measures the pitch of the real speaker and picks a male or a female voice to match; or force male / female;
  or choose one of the 30 Gemini voices (style and gender listed) / OpenAI voices yourself. System voices: pick any installed voice.
* **Emotion**: *Auto* listens to the real speaker on every line (pitch, pitch movement, loudness, pace) compared with the
  speaker's own usual values and gives the dub the same feeling: neutral, happy, excited, angry, sad, calm, serious or whisper.
  Or lock one emotion for the whole video. Any single line can be changed in the editor.
  Gemini voices get a plain-language style prompt, gpt-4o voices get speaking instructions, offline voices get pitch and pace changes.
* **Match loudness**: loud original lines get a louder dub, quiet ones a quieter dub.
* **Try the voice**: plays a short sample in the dub language with any emotion, before you spend a whole video on it.
* **Apply to all lines**: re-voices the dub you are editing with the new settings.

Auto emotion is a prosody heuristic, not a mind reader. It works best on clear single-speaker speech; check the emotion tags in the
editor and change any line that sounds off.

### Player

The video player is the PJ Player (`player/InPagePlayer.kt`): tap to show/hide controls, double tap for ±10 s, touch and hold for fast
speed, swipe for brightness / volume / seeking, screen lock, speed and track menus, floating mini window, full screen with rotation.

### Timeline accuracy

* Speech is recognised with timestamps; each line gets a slot `[start, end]` on the original timeline.
* Every dubbed clip is placed at **exactly the original start time** (sample accurate at 44.1 kHz).
* If a clip is longer than its slot it is time-compressed with WSOLA (pitch preserved) so it ends inside the slot, or at
  most slightly into the silence before the next line. Optional "stretch short lines" mode also slows short clips so they
  fill the slot exactly. Lines that still do not fit are marked on the timeline (amber = sped up, red = cut short).
* The mixed audio track is generated for the exact length of the video track; the video stream is copied, not re-encoded,
  so picture and sound cannot drift. Audio length matches the video within one AAC frame (about 23 ms).
* The editor shows both lanes on one clock: original waveform on top, dub clips with their original slots below. You can
  edit text, nudge start/end by 0.1 s, re-voice a line, add or delete lines, and hear each dub line before exporting.

## Using the app

1. **Offline models** (optional): download a Vosk model for the spoken language and install the system voice for the dub language.
2. Pick a video → choose *Spoken in the video* and *Dub in* → **Start AI dubbing**.
3. Check the timeline, edit lines, set the mix (original volume, dub volume, ducking) → **Export dubbed video**.
4. Save to gallery (`Movies/SmartVideoDub`) or share.

## Notes and limits

* Keep the screen on while processing (the app does this itself); processing runs in the app, not as a background service.
* Export needs an MP4-compatible video stream (H.264 / H.265). Other containers/codecs are reported with a clear message.
* Vosk has no Bengali model; use Whisper (Groq free key) for Bengali speech. Dubbing *into* Bengali/Hindi works with Gemini
  voices or with the phone's Bengali/Hindi system voice installed.
* ML Kit downloads its packs through Google Play services; on phones without them use the online translator.
* Gemini free tier is rate limited; the app retries automatically, long videos just take longer.
* Model names change. If an engine says "model not found", edit the model name in Settings.
* Vosk model files are Apache-2.0 (alphacephei.com/vosk/models). ML Kit, Groq, Gemini and OpenAI are subject to their own terms.
* One dubbing voice is used for the whole video, chosen from the average pitch of the speaker (no speaker separation, no voice cloning).

## Project layout

```
app/src/main/java/com/smartvideodub/app/
  MainActivity.kt, DubViewModel.kt      app shell and the dubbing pipeline
  audio/  AudioDecoder, Pcm, Wsola, Sync, VideoExporter   decode, time-fit, mix, AAC encode, MP4 mux
  ai/     Asr, Translate, Tts, ModelManager, Http          Vosk / Whisper, ML Kit / chat LLM, voices, downloads
  data/   Models, Storage                                  settings, segments, gallery saving
  audio/Prosody.kt                      speaker emotion, loudness and gender from the real voice
  player/ InPagePlayer                  PJ Player (overlay player with its own controls and gestures)
  ui/     Theme, Components, PlayerGlue, Home/Editor/Timeline/Result/Settings/Voice/Models screens
```
