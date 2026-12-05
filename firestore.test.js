const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ADMIN_UID = "admin_robiul_uid";
const SPOOF_ADMIN_UID = "spoof_uid";
const REGULAR_UID = "regular_user_uid";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function adminContext() {
  return testEnv.authenticatedContext(ADMIN_UID, {
    email: "mdrobiulislamy75@gmail.com",
    email_verified: true,
  });
}

function unverifiedAdminSpoofContext() {
  return testEnv.authenticatedContext(SPOOF_ADMIN_UID, {
    email: "mdrobiulislamy75@gmail.com",
    email_verified: false,
  });
}

function regularUserContext() {
  return testEnv.authenticatedContext(REGULAR_UID, {
    email: "someoneelse@gmail.com",
    email_verified: true,
  });
}

function fullConfigPayload(past) {
  return {
    latestVersionCode: 2,
    latestVersionName: "1.1",
    forceUpdate: false,
    updateTitle: "Pi Phone 1.1 Update",
    updateMessage: "Audio quality improved",
    updateUrl: "https://example.com/piphone.apk",
    announcementEnabled: true,
    announcementTitle: "System Notice",
    announcementBody: "Welcome to Pi Phone",
    announcementUrl: "https://example.com/notice",
    announcementActionLabel: "Learn More",
    maintenanceEnabled: false,
    maintenanceMessage: "",
    portalUrl: "https://amarip.net",
    balanceCheckerVisible: true,
    developerSectionVisible: true,
    developerSectionTitle: "Developer",
    useCustomSocialLinks: false,
    paidModeEnabled: false,
    paidLockFullApp: false,
    paidLockSipCalls: false,
    paidLockVideoCalls: true,
    paidLockRecording: true,
    paidLockBalancePortal: false,
    paidTitle: "Pi Phone Pro",
    paidMessage: "Paid mode is active. Enter your Pro license key or contact the administrator to unlock this feature.",
    paidPriceLabel: "BDT 200 / Lifetime",
    paidContactUrl: "https://robiulislam.pro.bd/",
    updatedByUid: ADMIN_UID,
    updatedAt: past,
  };
}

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

test("Verified Admin can create and update app_config/global matching full Kotlin payload", async () => {
  const adminDb = adminContext().firestore();
  const nowPast = new Date(Date.now() - 2000);

  await assertSucceeds(
    adminDb.collection("app_config").doc("global").set(fullConfigPayload(nowPast))
  );

  await assertSucceeds(
    adminDb.collection("app_config").doc("global").update({
      latestVersionCode: 3,
      latestVersionName: "1.2",
      developerSectionVisible: false,
      updatedByUid: ADMIN_UID,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("App clients can read app_config/global, cannot list or write app_config or admins", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("app_config").doc("global").set(
      fullConfigPayload(new Date(Date.now() - 5000))
    );
  });

  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const regularDb = regularUserContext().firestore();
  const spoofDb = unverifiedAdminSpoofContext().firestore();

  await assertSucceeds(unauthDb.collection("app_config").doc("global").get());

  await assertFails(unauthDb.collection("app_config").get());
  await assertFails(regularDb.collection("app_config").doc("global").update({
    latestVersionCode: 99,
    updatedByUid: REGULAR_UID,
    updatedAt: new Date(Date.now() - 1000),
  }));
  await assertFails(spoofDb.collection("app_config").doc("global").update({
    latestVersionCode: 99,
    updatedByUid: SPOOF_ADMIN_UID,
    updatedAt: new Date(Date.now() - 1000),
  }));

  await assertFails(regularDb.collection("admins").doc(REGULAR_UID).set({
    email: "someoneelse@gmail.com",
    createdAt: new Date(Date.now() - 1000),
  }));
});

test("Shadow update, extra @DocumentId 'id' field, and future timestamp rejected", async () => {
  const adminDb = adminContext().firestore();
  const past = new Date(Date.now() - 2000);

  await assertFails(
    adminDb.collection("broadcast_notices").doc("notice_1").set({
      id: "notice_1",
      title: "Notice",
      body: "Body",
      actionUrl: "",
      priority: "normal",
      published: true,
      authorUid: ADMIN_UID,
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertFails(
    adminDb.collection("broadcast_notices").doc("notice_2").set({
      title: "Future TS",
      body: "Tampered",
      actionUrl: "",
      priority: "urgent",
      published: true,
      authorUid: ADMIN_UID,
      createdAt: new Date(Date.now() + 60000),
      updatedAt: past,
    })
  );
});

test("Broadcast notices: Admin CRUD and client published==true filtered query succeed; unfiltered client list fails", async () => {
  const adminDb = adminContext().firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    adminDb.collection("broadcast_notices").doc("notice_pub").set({
      title: "New Version Out",
      body: "Please update Pi Phone for better audio.",
      actionUrl: "https://example.com/update",
      priority: "urgent",
      published: true,
      authorUid: ADMIN_UID,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    adminDb.collection("broadcast_notices").doc("notice_draft").set({
      title: "Draft Notice",
      body: "Not live yet",
      actionUrl: "",
      priority: "normal",
      published: false,
      authorUid: ADMIN_UID,
      createdAt: created,
      updatedAt: created,
    })
  );

  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const regularDb = regularUserContext().firestore();

  await assertSucceeds(
    unauthDb.collection("broadcast_notices").where("published", "==", true).get()
  );
  await assertFails(unauthDb.collection("broadcast_notices").get());
  await assertFails(regularDb.collection("broadcast_notices").doc("notice_draft").get());

  await assertFails(
    regularDb.collection("broadcast_notices").doc("notice_pub").update({
      title: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(regularDb.collection("broadcast_notices").doc("notice_pub").delete());

  await assertSucceeds(adminDb.collection("broadcast_notices").get());
  await assertSucceeds(
    adminDb.collection("broadcast_notices").doc("notice_pub").update({
      title: "Updated Alert",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(adminDb.collection("broadcast_notices").doc("notice_draft").delete());
});

test("Social links: Admin CRUD and client enabled==true query succeed; non-admin mutations and invalid URLs fail", async () => {
  const adminDb = adminContext().firestore();
  const created = new Date(Date.now() - 4000);

  await assertSucceeds(
    adminDb.collection("social_links").doc("fb_link").set({
      title: "Facebook",
      url: "https://www.facebook.com/robiul.scale",
      platform: "facebook",
      enabled: true,
      sortOrder: 0,
      authorUid: ADMIN_UID,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    adminDb.collection("social_links").doc("tg_hidden").set({
      title: "Telegram",
      url: "https://t.me/piphone",
      platform: "telegram",
      enabled: false,
      sortOrder: 1,
      authorUid: ADMIN_UID,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Invalid javascript: scheme rejected
  await assertFails(
    adminDb.collection("social_links").doc("bad_link").set({
      title: "XSS",
      url: "javascript:alert(1)",
      platform: "custom",
      enabled: true,
      sortOrder: 2,
      authorUid: ADMIN_UID,
      createdAt: created,
      updatedAt: created,
    })
  );

  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const regularDb = regularUserContext().firestore();

  await assertSucceeds(
    unauthDb.collection("social_links").where("enabled", "==", true).get()
  );
  await assertFails(unauthDb.collection("social_links").get());
  await assertFails(regularDb.collection("social_links").doc("tg_hidden").get());
  await assertFails(regularDb.collection("social_links").doc("fb_link").delete());

  await assertSucceeds(
    adminDb.collection("social_links").doc("fb_link").update({
      title: "Official Facebook",
      url: "https://www.facebook.com/new.page",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(adminDb.collection("social_links").doc("tg_hidden").delete());
});

test("App updates history: Admin CRUD, pause/activate, delete, and client active==true query succeed; non-admin mutations fail", async () => {
  const adminDb = adminContext().firestore();
  const created = new Date(Date.now() - 4000);

  await assertSucceeds(
    adminDb.collection("app_updates").doc("upd_v2").set({
      versionCode: 2,
      versionName: "1.1",
      forceUpdate: false,
      title: "Pi Phone v1.1 Update",
      message: "Improved call audio clarity",
      downloadUrl: "https://robiulislam.pro.bd/",
      active: true,
      authorUid: ADMIN_UID,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    adminDb.collection("app_updates").doc("upd_v3_paused").set({
      versionCode: 3,
      versionName: "1.2",
      forceUpdate: true,
      title: "Pi Phone v1.2 Beta",
      message: "Paused rollout",
      downloadUrl: "",
      active: false,
      authorUid: ADMIN_UID,
      createdAt: created,
      updatedAt: created,
    })
  );

  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const regularDb = regularUserContext().firestore();

  await assertSucceeds(
    unauthDb.collection("app_updates").where("active", "==", true).get()
  );
  await assertFails(unauthDb.collection("app_updates").get());
  await assertFails(regularDb.collection("app_updates").doc("upd_v3_paused").get());
  await assertFails(
    regularDb.collection("app_updates").doc("upd_v2").update({
      active: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(regularDb.collection("app_updates").doc("upd_v2").delete());

  // Admin can pause, edit, and delete history items; createdAt immutable
  await assertFails(
    adminDb.collection("app_updates").doc("upd_v2").update({
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(
    adminDb.collection("app_updates").doc("upd_v2").update({
      active: false,
      message: "Updated release notes",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(adminDb.collection("app_updates").doc("upd_v3_paused").delete());
});

test("Paid Mode config toggle and invalid paidContactUrl validation", async () => {
  const adminDb = adminContext().firestore();
  const regularDb = regularUserContext().firestore();
  const past = new Date(Date.now() - 3000);

  await assertSucceeds(
    adminDb.collection("app_config").doc("global").set(fullConfigPayload(past))
  );

  // Admin can toggle Paid Mode ON and customize paywall fields
  await assertSucceeds(
    adminDb.collection("app_config").doc("global").update({
      paidModeEnabled: true,
      paidLockFullApp: true,
      paidPriceLabel: "BDT 300",
      updatedByUid: ADMIN_UID,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Non-admin cannot turn Paid Mode OFF
  await assertFails(
    regularDb.collection("app_config").doc("global").update({
      paidModeEnabled: false,
      updatedByUid: REGULAR_UID,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Invalid javascript: scheme in paidContactUrl is rejected
  await assertFails(
    adminDb.collection("app_config").doc("global").update({
      paidContactUrl: "javascript:alert(1)",
      updatedByUid: ADMIN_UID,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Pro licenses: Admin CRUD, client get, one-time device claim, and anti-tamper rules", async () => {
  const adminDb = adminContext().firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const regularDb = regularUserContext().firestore();
  const created = new Date(Date.now() - 4000);

  // Too-short license ID (<6 chars) fails
  await assertFails(
    adminDb.collection("pro_licenses").doc("SHORT").set({
      label: "Bad Key",
      active: true,
      boundDeviceId: "",
      authorUid: ADMIN_UID,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Admin creates valid Pro license key
  await assertSucceeds(
    adminDb.collection("pro_licenses").doc("PIPRO-ABCD-1234").set({
      label: "Rahim VIP",
      active: true,
      boundDeviceId: "",
      authorUid: ADMIN_UID,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Unauthenticated client cannot list all licenses, only get exact key
  await assertFails(unauthDb.collection("pro_licenses").get());
  await assertSucceeds(unauthDb.collection("pro_licenses").doc("PIPRO-ABCD-1234").get());

  // Unauthenticated client cannot tamper with active/label/authorUid
  await assertFails(
    unauthDb.collection("pro_licenses").doc("PIPRO-ABCD-1234").update({
      active: false,
      boundDeviceId: "device_12345678",
      claimedAt: new Date(Date.now() - 1000),
    })
  );

  // Client claims unclaimed active key once for its deviceId
  await assertSucceeds(
    unauthDb.collection("pro_licenses").doc("PIPRO-ABCD-1234").update({
      boundDeviceId: "device_12345678",
      claimedAt: new Date(Date.now() - 1000),
    })
  );

  // Second device cannot steal/re-claim already bound key
  await assertFails(
    regularDb.collection("pro_licenses").doc("PIPRO-ABCD-1234").update({
      boundDeviceId: "other_device_9999",
      claimedAt: new Date(Date.now() - 500),
    })
  );

  // Admin can list, pause, unbind, and delete licenses
  await assertSucceeds(adminDb.collection("pro_licenses").get());
  await assertSucceeds(
    adminDb.collection("pro_licenses").doc("PIPRO-ABCD-1234").update({
      active: false,
      boundDeviceId: "",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertSucceeds(adminDb.collection("pro_licenses").doc("PIPRO-ABCD-1234").delete());
});
