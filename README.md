# Audio Extractor

An Android app that saves the sound of a video as an MP3 or WAV file, or what is said in it as a text file.
It needs Android 10 or later. MP3 and WAV work offline. Transcripts need the internet and your own API key.

## Install

Download `AudioExtractor.apk` from the [latest release](https://github.com/amir-sardarzadeh/AudioExtractor/releases/latest) to your phone, open it there, and allow installing from that source when asked.

## Use

1. Tap **Choose videos** and pick one or more videos. You can also use **Share** in your gallery and choose Audio Extractor.
2. Pick MP3 (128, 192 or 320 kbps) or WAV.
3. Tap **Extract audio**. Files are saved in `Music/Audio Extractor`.

## Make a transcript

1. Tap the gear, enter your key and tap **Save**. You only do this once.
2. Choose a video, pick **TXT**, the spoken language (Persian, Kurdish, Arabic or Auto) and who turns the speech into text.
3. Tap **Make transcript**. Files are saved in `Documents/Audio Extractor`.

With **Smooth out with GPT** on, you get two files:

- `name.txt`: the finished text, with mistakes fixed and unclear parts filled in
- `name - original.txt`: what the speech service heard. The finished text doesn't mark what was filled in, so compare the two where it matters.

The sound goes to the service you pick, and the text goes to OpenAI for smoothing. They charge you for it.

### Keys

- **OpenAI**: needed for smoothing, and for speech to text if you pick OpenAI. Create one at platform.openai.com/api-keys.
- **Google**: only needed if you pick Google, which lists Kurdish (Sorani) as supported. It takes a key file, not a plain API key:
  1. In console.cloud.google.com, create a project with billing and turn on the **Cloud Speech-to-Text API**.
  2. Under **IAM & Admin > Service Accounts**, create an account with the role **Cloud Speech Client**.
  3. Open it and choose **Keys > Add key > Create new key > JSON**. Get the file onto your phone.
  4. In the app, tap the gear, then **Choose key file**. Afterwards, delete the file from your phone's downloads.

The smoothing model is `gpt-6.1-terra` at the highest effort (max). You can type another model name in the settings.

## Build

Open this folder in Android Studio, or run this with `JAVA_HOME` set to a JDK 17 or newer:

    ./gradlew assembleRelease

While the project is inside OneDrive, build output goes to `AndroidDev/build/AudioExtractor` in your home folder.
Elsewhere it goes to the usual `app/build`. The release APK is signed with this computer's debug key.
To publish on Google Play, create your own signing key and set it in `app/build.gradle.kts`.

To test transcripts without keys or costs, build with `-PmockServer=http://10.0.2.2:8765` for the Android emulator
and run `tools/mock-server.mjs`. This makes a separate app that only talks to that server.

## Where things are

- `extract/AudioExtractor.kt`: reads and decodes the video's sound
- `extract/Mp3Sink.kt`, `extract/WavSink.kt`: write the two formats
- `transcribe/SpeechToText.kt`: OpenAI and Google speech to text
- `transcribe/TextSmoother.kt`: the smoothing and its instructions to the model
- `transcribe/Settings.kt`: keys, stored encrypted
- `ExtractionService.kt`: works through the list, also in the background
- `ui/ExtractorScreen.kt`, `ui/SettingsScreen.kt`: the screens
- `app/src/main/cpp`: LAME 3.100, the MP3 encoder (LGPL, see `lame/COPYING`)
