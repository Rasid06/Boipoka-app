const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_boipoka_123";
const BOB_UID = "bob_boipoka_456";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

function validProfilePayload(uid, createdAt) {
  return {
    userId: uid,
    displayName: "Amina Rahman",
    email: "amina@example.com",
    preferredTone: "literary",
    dailyGoal: 20,
    createdAt,
    updatedAt: createdAt,
  };
}

function validBookPayload(uid, createdAt) {
  return {
    userId: uid,
    title: "The Gardener",
    author: "Rabindranath Tagore",
    totalPages: 42,
    currentPage: 3,
    bookmarkedPages: [0, 3],
    lastOpenedAtMillis: 1700000000000,
    updatedAtMillis: 1700000000000,
    createdAt,
    updatedAt: createdAt,
  };
}

function validWordPayload(uid, createdAt) {
  return {
    userId: uid,
    bookId: "book_gardener_01",
    bookTitle: "The Gardener",
    word: "ephemeral",
    partOfSpeech: "adjective",
    banglaMeaning: "ক্ষণস্থায়ী, অস্থায়ী",
    literaryNote: "কাব্যিক প্রসঙ্গে ক্ষণিক সৌন্দর্য বোঝাতে ব্যবহৃত।",
    contextSentence: "Youth is ephemeral like morning dew on lotus leaves.",
    pronunciation: "ih-FEM-er-uhl",
    pageNumber: 2,
    masteryLevel: 1,
    reviewCount: 2,
    easeFactor: 2.5,
    nextReviewAtMillis: 1700086400000,
    starred: true,
    updatedAtMillis: 1700000000000,
    createdAt,
    updatedAt: createdAt,
  };
}

function validPageNotePayload(uid, createdAt) {
  return {
    userId: uid,
    bookId: "book_gardener_01",
    pageNumber: 0,
    tone: "literary",
    englishExcerpt: "Servant, have mercy on me.",
    banglaTranslation: "ভৃত্য, আমার প্রতি সদয় হও।",
    literaryNotes: "সাহিত্যিক ভাবানুবাদ।",
    summaryHeadline: "আত্মনিবেদনের সূচনা",
    summaryBangla: "এই পৃষ্ঠায় কবি ভালোবাসা ও সেবার গভীর তাৎপর্য তুলে ধরেছেন।",
    keyPoints: ["ভালোবাসার বিনম্র প্রকাশ", "কাব্যিক উপমা"],
    updatedAtMillis: 1700000000000,
    createdAt,
    updatedAt: createdAt,
  };
}

test("Unauthenticated user: denied all reads and writes across collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const ts = new Date(Date.now() - 2000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).set(validProfilePayload(ALICE_UID, ts)));
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("books").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("wordbook").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("page_notes").get());
});

test("UserProfile: owner create, partial update, reject ghost fields and immutable mutations", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set(validProfilePayload(ALICE_UID, created))
  );

  // Partial update succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      preferredTone: "modern",
      dailyGoal: 30,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject listing root /users
  await assertFails(aliceDb.collection("users").get());

  // Reject immutable createdAt modification
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject ghost field / role escalation
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      dailyGoal: 25,
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("BookRecord: owner CRUD + list succeeds; cross-user and invalid payloads fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  const aliceBooks = aliceDb.collection("users").doc(ALICE_UID).collection("books");
  await assertSucceeds(aliceBooks.doc("book_gardener_01").set(validBookPayload(ALICE_UID, created)));
  await assertSucceeds(aliceBooks.get());

  await assertSucceeds(
    aliceBooks.doc("book_gardener_01").update({
      currentPage: 8,
      bookmarkedPages: [0, 3, 8],
      lastOpenedAtMillis: 1700000100000,
      updatedAtMillis: 1700000100000,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject @DocumentId 'id' field written in payload
  await assertFails(
    aliceBooks.doc("book_bad_id").set({
      ...validBookPayload(ALICE_UID, created),
      id: "book_bad_id",
    })
  );

  // Cross-user denied
  const bobViewOfAlice = bobDb.collection("users").doc(ALICE_UID).collection("books");
  await assertFails(bobViewOfAlice.get());
  await assertFails(bobViewOfAlice.doc("book_gardener_01").get());
  await assertFails(bobViewOfAlice.doc("book_gardener_01").delete());

  // Owner delete succeeds
  await assertSucceeds(aliceBooks.doc("book_gardener_01").delete());
});

test("WordEntry: owner CRUD + flashcard review update succeeds; validation bounds enforced", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  const aliceWords = aliceDb.collection("users").doc(ALICE_UID).collection("wordbook");
  await assertSucceeds(aliceWords.doc("word_01").set(validWordPayload(ALICE_UID, created)));
  await assertSucceeds(aliceWords.get());

  // Flashcard SM-2 review update
  await assertSucceeds(
    aliceWords.doc("word_01").update({
      masteryLevel: 3,
      reviewCount: 3,
      easeFactor: 2.6,
      nextReviewAtMillis: 1700259200000,
      starred: false,
      updatedAtMillis: 1700000500000,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject out-of-bounds masteryLevel
  await assertFails(
    aliceWords.doc("word_01").update({
      masteryLevel: 99,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Cross-user denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("wordbook").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("wordbook").doc("word_01").get());
});

test("PageNote: owner CRUD + list succeeds; invalid tone and cross-user denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  const aliceNotes = aliceDb.collection("users").doc(ALICE_UID).collection("page_notes");
  await assertSucceeds(aliceNotes.doc("note_book01_p0_literary").set(validPageNotePayload(ALICE_UID, created)));
  await assertSucceeds(aliceNotes.get());

  await assertSucceeds(
    aliceNotes.doc("note_book01_p0_literary").update({
      summaryHeadline: "আপডেটেড সারসংক্ষেপ",
      updatedAtMillis: 1700000900000,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Invalid tone rejected
  await assertFails(
    aliceNotes.doc("note_bad_tone").set({
      ...validPageNotePayload(ALICE_UID, created),
      tone: "invalid_tone",
    })
  );

  // Cross-user denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("page_notes").get());
});

test("GlossaryRecord: owner CRUD + lock toggle succeeds; ghost fields and cross-user denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  const payload = {
    userId: ALICE_UID,
    documentId: "boipoka_sample_v9",
    sourceTerm: "Padma",
    targetTerm: "পদ্মা",
    sourceLanguage: "en",
    targetLanguage: "bn",
    notes: "Keep river name consistent",
    approved: true,
    locked: true,
    updatedAtMillis: 1700000000000,
    createdAt: created,
    updatedAt: created,
  };

  const aliceGlossary = aliceDb.collection("users").doc(ALICE_UID).collection("glossary");
  await assertSucceeds(aliceGlossary.doc("gloss_01").set(payload));
  await assertSucceeds(aliceGlossary.get());

  await assertSucceeds(
    aliceGlossary.doc("gloss_01").update({
      locked: false,
      notes: "Unlocked for revision",
      updatedAtMillis: 1700000500000,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject ghost field
  await assertFails(
    aliceGlossary.doc("gloss_bad").set({
      ...payload,
      isAdmin: true,
    })
  );

  // Cross-user denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("glossary").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("glossary").doc("gloss_01").delete());

  // Owner delete succeeds
  await assertSucceeds(aliceGlossary.doc("gloss_01").delete());
});

test("V14 sync fields: BookRecord shelfName/favorite and WordEntry highlightColor/personalNote/indices validated", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);

  const aliceBooks = aliceDb.collection("users").doc(ALICE_UID).collection("books");
  await assertSucceeds(
    aliceBooks.doc("book_v14_01").set({
      ...validBookPayload(ALICE_UID, created),
      shelfName: "IELTS Prep",
      favorite: true,
    })
  );

  // Reject oversized shelfName
  await assertFails(
    aliceBooks.doc("book_v14_bad_shelf").set({
      ...validBookPayload(ALICE_UID, created),
      shelfName: "X".repeat(80),
      favorite: false,
    })
  );

  const aliceWords = aliceDb.collection("users").doc(ALICE_UID).collection("wordbook");
  await assertSucceeds(
    aliceWords.doc("word_v14_01").set({
      ...validWordPayload(ALICE_UID, created),
      highlightColor: "mint",
      personalNote: "Remember this metaphor for essay writing.",
      startWordIndex: 14,
      endWordIndex: 19,
    })
  );

  // Update highlightColor & personalNote succeeds
  await assertSucceeds(
    aliceWords.doc("word_v14_01").update({
      highlightColor: "lavender",
      personalNote: "Updated study note",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject invalid negative startWordIndex (< -1)
  await assertFails(
    aliceWords.doc("word_v14_01").update({
      startWordIndex: -5,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

