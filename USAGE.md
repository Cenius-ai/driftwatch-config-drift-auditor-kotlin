# USAGE — walking through Driftwatch

Everything below happens in the running app (`sh gradlew run --console=plain`, then
<http://localhost:8080>). Sign in as `cenius@cenius.ai` / `cenius`.

## 1. Read the estate at a glance

After signing in you land on **Drift overview**. The bento shows, from the seeded data:

* **Open findings** — 11 of the 13 findings recorded by the live run;
* **Compliant hosts** — 6 of 14 matched every baseline key;
* **Critical open** — 5 (missing keys and `security.*` regressions);
* the **drift trend per host group** line chart over the last eight completed runs;
* **Recent audit runs** and an **attention queue** of the highest-severity open findings.

Every number is computed from the database at request time. Nothing is hardcoded.

## 2. Work the drift report

1. Click **Drift report** in the rail.
2. Filter by severity `critical` and apply — the table narrows and the header states
   `filtered by severity critical`.
3. Click **Review** on a row (for example `edge-fra-02 · security.ssh.permit_root_login`).
4. The finding page shows the declared baseline (`no`) against what the host reported (`yes`), the
   severity, and the run that recorded it.

## 3. Acknowledge a finding

On the finding page, type a note and press **Acknowledge**.

* The finding turns **Acknowledged** and the note is kept with the operator name.
* Go to **Baselines** — the group's expected value is unchanged. Acknowledgement records a decision,
  it does not rewrite the contract.
* Run a new audit (**Run audit** in the rail, or "Run audit now" on the audits page). The same
  finding reappears already acknowledged, because the recorded value has not changed.

## 4. Accept a value as the new baseline

On another finding where the host reported a real value (for example `ci-runner-01 · nginx.tls_protocols`),
press **Accept as the new baseline** and confirm.

* The group baseline now reads the recorded value — check **Baselines → Build Fleet**.
* The finding is marked **Accepted**, and older runs still show the value they recorded: open any
  earlier run from **Audit runs** and compare.
* A finding whose recorded value is *missing* cannot be accepted; the button is disabled and the page
  explains why. Fix the host or acknowledge the finding instead.

## 5. Enrol a host

1. **Host inventory → Enrol host**.
2. Fill in `edge-fra-05`, pick `Edge Frankfurt`, `Ubuntu 24.04 LTS`, `10.20.4.15`, agent `1.8.2`.
3. Submit — you land on the host page with the group baseline already recorded, so it reports as
   compliant until its agent checks in with something different.
4. Reload `/hosts`: the new host is in the inventory.

Submit an invalid hostname (for example `Edge FRA 05!`) to see field-level validation with the typed
values preserved.

## 6. Change a baseline key

1. **Baselines → Edge Frankfurt**.
2. Under *Add or update a baseline key* choose `setting`, key `security.ssh.password_authentication`,
   expected value `no`, and save.
3. The key is upserted with your username and a UTC timestamp. A subsequent audit compares hosts
   against the new expectation.

## 7. Trends

**Host groups → a group** shows that group's own trend chart plus every one of its hosts. The numbers
under the chart are the same series in text form, oldest to newest, so the chart is never the only
place the data lives.

## 8. Sign out

**Sign out** in the rail clears the session server-side; any signed-out hit on a protected page
bounces to the login form with the originally requested path preserved.
