/* DealRadar: delete my account on the web. Confirms who you are with Google (a Firebase sign-in popup) or with a one-time code texted to
   your mobile number (Firebase phone sign-in), then asks the server to delete the account (DELETE /v1/me). Plain script, no build step. */
(function () {
  "use strict";
  var cfgEl = document.getElementById("dr-config");
  var cfg = cfgEl ? JSON.parse(cfgEl.textContent) : {};
  var $ = function (id) { return document.getElementById(id); };
  var steps = ["step-phone", "step-code", "step-confirm", "step-done"];
  var status = $("status");
  var auth = null, confirmation = null, verifier = null, busy = false;

  function show(id) { steps.forEach(function (s) { $(s).hidden = s !== id; }); var f = $(id).querySelector("input, button"); if (f && id !== "step-done") f.focus(); }
  function say(msg, kind) { status.textContent = msg || ""; status.className = "status" + (kind ? " " + kind : ""); }
  function setBusy(b) { busy = b; document.querySelectorAll("#flow button").forEach(function (x) { if (x.id !== "delete") x.disabled = b; }); $("delete").disabled = b || !$("understand").checked; }

  // Same rule as the app: a Pakistani mobile number, written any usual way -> +923XXXXXXXXX.
  function normalize(raw) {
    var d = String(raw).replace(/\D/g, "");
    var national = null;
    if (d.indexOf("92") === 0 && d.length === 12) national = d.slice(2);
    else if (d.charAt(0) === "0" && d.length === 11) national = d.slice(1);
    else if (d.length === 10) national = d;
    return national && national.charAt(0) === "3" && national.length === 10 ? "+92" + national : null;
  }
  function pretty(e164) { return e164.replace(/^\+92(\d{3})(\d{7})$/, "+92 $1 $2"); }

  var MESSAGES = {
    "auth/invalid-phone-number": "That doesn't look like a valid mobile number.",
    "auth/missing-phone-number": "Enter your mobile number first.",
    "auth/too-many-requests": "Too many tries. Please wait a while and try again.",
    "auth/quota-exceeded": "We can't send more codes right now. Please try again later.",
    "auth/invalid-verification-code": "That code is not right. Check it and try again.",
    "auth/code-expired": "That code has expired. Go back and ask for a new one.",
    "auth/captcha-check-failed": "We couldn't check that you're a person. Reload the page and try again.",
    "auth/network-request-failed": "We couldn't reach the server. Check your connection and try again.",
    "auth/popup-blocked": "Your browser blocked the sign-in window. Allow pop-ups for this page and try again.",
    "auth/operation-not-allowed": "Sign-in with Google isn't turned on yet. Please email us.",
    "auth/unauthorized-domain": "This website address isn't allowed for Google sign-in yet. Please email us.",
    "auth/account-exists-with-different-credential": "That email is already used by another kind of sign-in. Please email us."
  };
  // Closing the Google window is a choice, not an error.
  var QUIET = { "auth/popup-closed-by-user": 1, "auth/cancelled-popup-request": 1, "auth/user-cancelled": 1 };
  function explain(e) {
    var code = (e && e.code) || "";
    if (code) console.warn("DealRadar delete page:", code);
    return MESSAGES[code] || "Something went wrong" + (code ? " (" + code + ")" : "") + ". Please try again, or email us.";
  }

  function newVerifier() {
    if (verifier) { try { verifier.clear(); } catch (e) { /* already gone */ } }
    verifier = new firebase.auth.RecaptchaVerifier("recaptcha-container", { size: "invisible" });
  }

  function init() {
    if (!cfg.firebase || typeof firebase === "undefined") {
      $("flow").hidden = true;
      var u = $("unavailable"); if (u) u.hidden = false;
      return;
    }
    firebase.initializeApp(cfg.firebase);
    auth = firebase.auth();
    if (cfg.authEmulator) { auth.useEmulator(cfg.authEmulator); auth.settings.appVerificationDisabledForTesting = true; }
    newVerifier();
    wire();
  }

  // The last step before deleting: shows which account is about to go.
  function confirmFor(label) {
    setBusy(false); say("");
    $("confirm-phone").textContent = label;
    $("understand").checked = false; $("delete").disabled = true; show("step-confirm");
  }

  function wire() {
    var phone = null;

    $("google").addEventListener("click", function () {
      if (busy) return;
      say("Opening Google…"); setBusy(true);
      var provider = new firebase.auth.GoogleAuthProvider();
      provider.setCustomParameters({ prompt: "select_account" });
      auth.signInWithPopup(provider).then(function (cred) {
        confirmFor((cred.user && cred.user.email) || "this Google account");
      }, function (e) { setBusy(false); say((e && QUIET[e.code]) ? "" : explain(e), "error"); });
    });

    $("step-phone").addEventListener("submit", function (ev) {
      ev.preventDefault(); if (busy) return;
      phone = normalize($("phone").value);
      if (!phone) { say("Enter a Pakistani mobile number, like 0300 1234567.", "error"); $("phone").focus(); return; }
      say("Sending the code…"); setBusy(true);
      auth.signInWithPhoneNumber(phone, verifier).then(function (c) {
        confirmation = c; setBusy(false); say("");
        $("sent-to").textContent = pretty(phone); $("code").value = ""; show("step-code");
      }, function (e) { newVerifier(); setBusy(false); say(explain(e), "error"); });
    });

    $("step-code").addEventListener("submit", function (ev) {
      ev.preventDefault(); if (busy) return;
      var code = $("code").value.replace(/\D/g, "");
      if (code.length !== 6) { say("Enter the 6-digit code.", "error"); $("code").focus(); return; }
      say("Checking the code…"); setBusy(true);
      confirmation.confirm(code).then(function (cred) {
        confirmFor(pretty(cred.user.phoneNumber || phone));
      }, function (e) { setBusy(false); say(explain(e), "error"); });
    });

    $("back").addEventListener("click", function () { newVerifier(); say(""); show("step-phone"); });
    $("understand").addEventListener("change", function () { $("delete").disabled = busy || !$("understand").checked; });
    $("cancel").addEventListener("click", function () { auth.signOut().then(function () { say("Nothing was deleted."); show("step-phone"); newVerifier(); }); });

    $("step-confirm").addEventListener("submit", function (ev) {
      ev.preventDefault(); if (busy || !$("understand").checked || !auth.currentUser) return;
      say("Deleting…"); setBusy(true);
      auth.currentUser.getIdToken().then(function (token) {
        return fetch((cfg.apiBase || "") + "/v1/me", { method: "DELETE", headers: { Authorization: "Bearer " + token }, cache: "no-store" });
      }).then(function (res) {
        if (res.ok) return res.json().then(done);
        return res.json().catch(function () { return {}; }).then(function (b) {
          setBusy(false);
          say(res.status === 401 ? "We couldn't confirm your sign-in. Start again." :
              res.status === 502 ? "Your records were deleted, but we couldn't finish removing your sign-in. Press Delete again to finish." :
              (b && b.message) || "Something went wrong on our side. Please try again.", "error");
        });
      }, function (e) { setBusy(false); say(e && e.code ? explain(e) : "We couldn't reach the server. Nothing was deleted. Check your connection and try again.", "error"); });
    });
  }

  function done(r) {
    var items = [];
    items.push("Your sign-in was removed.");
    if (r.codesRemoved) items.push(r.codesRemoved + (r.codesRemoved === 1 ? " unused or expired code was deleted." : " unused or expired codes were deleted."));
    if (r.usedCodesUnlinked) items.push(r.usedCodesUnlinked + (r.usedCodesUnlinked === 1 ? " code you already used was unlinked from you." : " codes you already used were unlinked from you."));
    if (r.reportsRemoved) items.push(r.reportsRemoved + (r.reportsRemoved === 1 ? " report you filed was deleted." : " reports you filed were deleted."));
    if (r.merchantSuspended) items.push("Your business was suspended until the DealRadar team gives it a new owner.");
    var ul = $("summary"); ul.textContent = "";
    items.forEach(function (t) { var li = document.createElement("li"); li.textContent = t; ul.appendChild(li); });
    setBusy(false); say(""); show("step-done");
    $("step-done").querySelector("h2").setAttribute("tabindex", "-1"); $("step-done").querySelector("h2").focus();
    auth.signOut().catch(function () { /* the account is already gone */ });
  }

  if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", init); else init();
})();
