/**
 * Seeds ONLY Firebase project "aistudio-517801", database "homepaper-municipalities".
 * NEVER touches LinkPlan database or (default).
 *
 * Usage:
 *   npm install firebase-admin
 *   GOOGLE_APPLICATION_CREDENTIALS=/path/to/service-account.json node docs/firebase-seed/seed_firestore.mjs
 */
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { initializeApp, applicationDefault } from "firebase-admin/app";
import { getFirestore } from "firebase-admin/firestore";

const TARGET_PROJECT_ID = "aistudio-517801";
const TARGET_DATABASE_ID = "homepaper-municipalities";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const bundle = JSON.parse(fs.readFileSync(path.join(__dirname, "seed-bundle.json"), "utf8"));

if (bundle.targetProjectId !== TARGET_PROJECT_ID || bundle.targetDatabaseId !== TARGET_DATABASE_ID) {
  throw new Error("Safety check failed: target project/database mismatch.");
}

const app = initializeApp({
  credential: applicationDefault(),
  projectId: TARGET_PROJECT_ID,
});

const db = getFirestore(app, TARGET_DATABASE_ID);

async function main() {
  for (const [collectionName, docs] of Object.entries(bundle.collections)) {
    for (const [docId, data] of Object.entries(docs)) {
      await db.collection(collectionName).doc(docId).set(data);
      const snap = await db.collection(collectionName).doc(docId).get();
      if (!snap.exists) {
        throw new Error(`Read-back verification failed: ${collectionName}/${docId}`);
      }
      console.log(`Seeded & verified: ${collectionName}/${docId} (packVersion=${snap.get("packVersion")})`);
    }
  }
  console.log("All municipality documents seeded and verified in homepaper-municipalities.");
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
