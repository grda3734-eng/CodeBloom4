/**
 * Optional Firebase Cloud Functions (Gen 2) + Google Cloud Secret Manager proxy template
 * for teams deploying on Firebase Blaze who want zero client-side key exposure.
 *
 * Deploy with:
 *   firebase functions:secrets:set AGNES_API_KEY
 *   firebase deploy --only functions
 */
const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { defineSecret } = require("firebase-functions/params");

const agnesApiKey = defineSecret("AGNES_API_KEY");
const AGNES_BASE_URL = "https://apihub.agnes-ai.com";

exports.createAgnesVideo = onCall(
  { secrets: [agnesApiKey], enforceAppCheck: true },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "Google Sign-In is required.");
    }
    const response = await fetch(`${AGNES_BASE_URL}/v1/videos`, {
      method: "POST",
      headers: {
        Authorization: `Bearer ${agnesApiKey.value()}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify(request.data),
    });
    const text = await response.text();
    if (!response.ok) {
      throw new HttpsError("internal", `Agnes API error (${response.status}): ${text}`);
    }
    return JSON.parse(text);
  }
);

exports.pollAgnesVideo = onCall(
  { secrets: [agnesApiKey], enforceAppCheck: true },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "Google Sign-In is required.");
    }
    const { video_id, model_name } = request.data || {};
    if (!video_id || !model_name) {
      throw new HttpsError("invalid-argument", "video_id and model_name are required.");
    }
    const url = `${AGNES_BASE_URL}/agnesapi?video_id=${encodeURIComponent(video_id)}&model_name=${encodeURIComponent(model_name)}`;
    const response = await fetch(url, {
      method: "GET",
      headers: {
        Authorization: `Bearer ${agnesApiKey.value()}`,
        Accept: "application/json",
      },
    });
    const text = await response.text();
    if (!response.ok) {
      throw new HttpsError("internal", `Agnes poll error (${response.status}): ${text}`);
    }
    return JSON.parse(text);
  }
);
