# Agnes Studio — Setup, Security & Verification Guide

## 1. Official Agnes AI Video API Compliance
This app strictly follows the official Agnes AI Video API reference (`https://github.com/1038lab/Agnes-AI/blob/main/references/api.md`) and model catalog (`https://github.com/AgnesAI-Labs/skills/blob/main/agnes-ai-models/references/model_catalog.md`):

- **Base URL**: `https://apihub.agnes-ai.com`
- **Create Video**: `POST /v1/videos`
- **Poll Status**: `GET /agnesapi?video_id={VIDEO_ID}&model_name={MODEL_ID}`
- **Auth**: `Authorization: Bearer <PERSONAL_AGNES_API_KEY>`
- **Supported Models & Strict Capability Enforcement**:
  - `agnes-video-2.5-flash`: `720P` only, up to 5 reference images, up to 3 reference audios, **no** reference video input.
  - `agnes-video-2.5`: `720P`, `1080P`, `1K`, `2K`, up to 8 reference images, reference audio, and conservative limit of 1 accessible HTTPS reference video URL.
- **Supported Modes**: `text`, `img2video` (`first_frame`), `keyframe` (`first_frame` + `last_frame`), `reference` (`images`, `audios`, `videos`).
- **Exact Request Fields**: `model`, `prompt`, `mode`, `seconds` (`4, 5, 6, 8, 10, 12`), `size`, `aspect_ratio` (`16:9, 9:16, 1:1, 4:3, 3:4, 21:9`), `seed`, `first_frame`, `last_frame`, `images`, `audios`, `videos`, `n=1`.
- **Timeout & Retry Safety**: Timed-out `POST /v1/videos` requests are **never** automatically retried (preventing duplicate billable jobs). Polling uses exponential backoff on HTTP 429 and resumes cleanly via stored `agnesVideoId`.

## 2. Personal API Key Security & Optional Cloud Functions Proxy
- **No Hardcoded Keys**: No Agnes API key is packaged in the APK, `strings.xml`, `.env`, or Firestore.
- **On-Device Storage**: Users enter their personal Agnes API key in the Setup or Settings screen. It is encrypted at rest using **Android Keystore AES-256-GCM** (`SecureApiKeyManager`) and keyed per authenticated Google UID. Only non-secret connection status (`connected`, masked `keyHint`, `preferredModel`) is synced to Firestore.
- **Optional Firebase Cloud Functions + Secret Manager Proxy (Firebase Blaze)**:
  Because mobile clients holding decrypted keys in memory cannot be guaranteed immune to root/RAM inspection, `/firebase-functions/index.js` provides a ready-to-deploy Firebase Callable Function template (`validateAgnesKey`, `createAgnesVideo`, `pollAgnesVideo`) backed by Google Cloud Secret Manager / KMS if you choose to deploy on Firebase Blaze.

## 3. Firebase Products Active in This Project
- **Firebase Auth**: Google Sign-In via Jetpack Credential Manager (`GetSignInWithGoogleOption`).
- **Cloud Firestore**: Database ID configured in `res/values/firebase_applet_config.xml`, protected by strict per-UID zero-trust rules in `firestore.rules`.
- **Firebase AI Logic (`Firebase.ai`) + App Check**: Powers Gemini prompt enhancement, structured JSON multi-scene storyboards, continuation prompt generation, Director AI chat, Nano Banana (`1K/2K/4K`) reference images, and Gemini TTS voiceovers.

## 4. Running Local Verification Tests
```bash
# Run Firestore security rules emulator test suite (requires Firebase CLI + emulator on port 8085)
FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js

# Run Android unit & Robolectric tests
./gradlew :app:testDebugUnitTest
```
