const { onSchedule } = require("firebase-functions/v2/scheduler");
const { logger } = require("firebase-functions");
const admin = require("firebase-admin");

admin.initializeApp();

const MAX_RELAY_TTL_MS = 10 * 60 * 1000; // 10 minutes (matches Privacy Policy & Play Store Data Safety)

/**
 * Sweeps undelivered encrypted relay envelopes older than 10 minutes across
 * `/pairs/{pairId}/inbox/mac` and `/pairs/{pairId}/inbox/android`.
 *
 * Uses shallow key listing so large ciphertext blobs are never downloaded
 * just to enumerate pairs; only active inboxes with expired timestamps are pruned.
 */
exports.sweepExpiredRelayPayloads = onSchedule(
  {
    schedule: "every 5 minutes",
    region: "us-central1",
    memory: "256MiB",
    timeoutSeconds: 120,
  },
  async () => {
    const db = admin.database();
    const cutoffMs = Date.now() - MAX_RELAY_TTL_MS;

    // Fetch shallow pair keys via REST/Admin or snapshot keys without pulling payloads
    const dbUrl = db.app.options.databaseURL;
    const tokenResult = await admin.app().options.credential.getAccessToken();
    const shallowResp = await fetch(
      `${dbUrl.replace(/\/$/, "")}/pairs.json?shallow=true`,
      {
        headers: { Authorization: `Bearer ${tokenResult.access_token}` },
      }
    );

    if (!shallowResp.ok) {
      logger.error("Failed shallow pairs fetch", { status: shallowResp.status });
      return;
    }

    const pairKeysObj = await shallowResp.json();
    if (!pairKeysObj || typeof pairKeysObj !== "object") {
      return;
    }

    const pairIds = Object.keys(pairKeysObj);
    let deletedCount = 0;

    for (const pairId of pairIds) {
      for (const target of ["mac", "android"]) {
        const inboxRef = db.ref(`pairs/${pairId}/inbox/${target}`);
        const expiredSnap = await inboxRef
          .orderByChild("createdAtMs")
          .endAt(cutoffMs)
          .once("value");

        if (!expiredSnap.exists()) continue;

        const updates = {};
        expiredSnap.forEach((child) => {
          updates[child.key] = null;
          deletedCount += 1;
        });

        if (Object.keys(updates).length > 0) {
          await inboxRef.update(updates);
        }
      }
    }

    if (deletedCount > 0) {
      logger.info("Swept expired E2EE relay envelopes", {
        deletedCount,
        scannedPairs: pairIds.length,
      });
    }
  }
);
