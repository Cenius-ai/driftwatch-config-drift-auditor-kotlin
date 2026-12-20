/* Driftwatch UI behaviour: no inline handlers anywhere, everything attaches here. */
(function () {
  "use strict";

  function onReady(handler) {
    if (document.readyState === "loading") {
      document.addEventListener("DOMContentLoaded", handler);
    } else {
      handler();
    }
  }

  /* Show/hide the password field on the sign-in form. */
  function wirePasswordToggles() {
    document.querySelectorAll("[data-toggle-password]").forEach(function (button) {
      var targetId = button.getAttribute("data-toggle-password");
      var field = document.getElementById(targetId);
      if (!field) return;
      button.addEventListener("click", function () {
        var showing = field.getAttribute("type") === "text";
        field.setAttribute("type", showing ? "password" : "text");
        button.setAttribute("aria-pressed", showing ? "false" : "true");
        button.textContent = showing ? "Show" : "Hide";
      });
    });
  }

  /* One-click demo fill: still goes through the real login form and its CSRF token. */
  function wireDemoLogin() {
    document.querySelectorAll("[data-demo-login]").forEach(function (button) {
      button.addEventListener("click", function () {
        var form = button.closest("form") || document.querySelector("form");
        var identifier = document.getElementById("identifier");
        var password = document.getElementById("password");
        if (!form || !identifier || !password) return;
        identifier.value = button.getAttribute("data-demo-email") || "";
        password.value = button.getAttribute("data-demo-password") || "";
        if (typeof form.requestSubmit === "function") {
          form.requestSubmit();
        } else {
          form.submit();
        }
      });
    });
  }

  /* Confirm destructive actions (accepting a value as the new baseline). */
  function wireConfirmations() {
    document.querySelectorAll("[data-confirm]").forEach(function (form) {
      form.addEventListener("submit", function (event) {
        if (!window.confirm(form.getAttribute("data-confirm"))) {
          event.preventDefault();
        }
      });
    });
  }

  /*
   * Re-entrancy guard: once a guarded form is submitted the submit button disables, so a
   * double-click cannot create two records. Re-enabled if an invalid field blocks submission.
   */
  function wireSubmitGuards() {
    document.querySelectorAll("form[data-guard]").forEach(function (form) {
      form.addEventListener("submit", function (event) {
        if (form.getAttribute("data-submitting") === "true") {
          event.preventDefault();
          return;
        }
        if (typeof form.checkValidity === "function" && !form.checkValidity()) {
          return;
        }
        form.setAttribute("data-submitting", "true");
        var submit = form.querySelector("button[type=submit]");
        if (submit) {
          submit.setAttribute("disabled", "disabled");
          submit.setAttribute("aria-busy", "true");
        }
        window.setTimeout(function () {
          form.removeAttribute("data-submitting");
          if (submit) {
            submit.removeAttribute("disabled");
            submit.removeAttribute("aria-busy");
          }
        }, 6000);
      });
    });
  }

  /* Focus the first empty field on long forms so the next input is one keystroke away. */
  function focusFirstEmptyField() {
    var form = document.querySelector("form[data-autofocus-first]");
    if (!form) return;
    var fields = form.querySelectorAll("input:not([type=hidden]), select, textarea");
    for (var i = 0; i < fields.length; i++) {
      if (!fields[i].value) {
        fields[i].focus();
        return;
      }
    }
  }

  onReady(function () {
    wirePasswordToggles();
    wireDemoLogin();
    wireConfirmations();
    wireSubmitGuards();
    focusFirstEmptyField();
  });
})();
