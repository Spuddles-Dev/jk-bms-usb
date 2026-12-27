> Historical branch notes. Check [build status](../JkBmsApp/BUILD_STATUS.md) for the integrated monitoring preview. Earlier test counts and checklists apply only to the development branch.

> Progress update, 12 September 2026: phases 1–2 and the phase-3 configuration software safeguards are implemented in this checkout. Continue with phase 4's bounded persistence work. Hardware layout/ACK acceptance remains unresolved; use `JkBmsApp/BUILD_STATUS.md` and the implementation progress at the end of `development-plan-2026-09-10.md` for current evidence. The handoff details below describe the earlier audit state.

# Development handoff — fmb-dev-linux

Historical handoff: consult the implementation progress in `development-plan-2026-09-10.md` and `../JkBmsApp/BUILD_STATUS.md` for subsequent fixes and current validation.

Prepared 10 September 2026 in response to: “hand-off development to fmb-dev-linux creating a repo under /home/spuddles/GitHub”.

**Repository**

- Host alias: fmb-dev-linux; SSH user: spuddles.
- Checkout: /home/spuddles/GitHub/jk-bms-usb.
- Origin: https://github.com/Spuddles-Dev/jk-bms-usb.git.
- Audited source commit: f7fb5e66dab331c2251efe774ee3f7fa387729a0.
- Handoff branch: codex/development-handoff.
- Plan: [development-plan-2026-09-10.md](/home/spuddles/GitHub/jk-bms-usb/docs/development-plan-2026-09-10.md).
- Source task ID: 01a089f5-9141-7520-9ac4-196a176e9420.

The repository history and audit document have been transferred. Source links in the Linux plan were rewritten from the Windows checkout root; cited line numbers still describe the audited commit. No application fixes were included in this handoff.

**Start development**

Read JkBmsApp/AGENTS.md and the development plan, then implement phase 1 in small, reviewable changes. Run build commands from JkBmsApp/. The audit supersedes stale factual claims in repository guidance: lint exists, there are 267 protocol tests, and write ACK/counter semantics remain unresolved.

1. Regenerate the complete compatible Gradle wrapper bundle, track its JAR through a narrow ignore exception, make gradlew executable, and pin the distribution checksum.
2. Fix java.util.Base64 usage for declared minSdk 21 while preserving the existing stored encoding; cover round trips and existing rows on API 21/25 and a modern API.
3. Supply the referenced ProGuard file, establish appropriate instrumented-test setup and CI, and reconcile JDK/setup instructions.
4. Require unit tests, lintDebug, assembleDebug and assembleRelease to succeed. Verify the Windows wrapper as well as a clean Linux checkout. Keep dependency upgrades separately validated.
5. Continue with the remaining plan phases: session ownership and serialized transport; trustworthy configuration writes; bounded persistence; monitoring/export flows; hardware and release validation. Track completed work and outstanding validation in the plan.

**Verified audit baseline**

- The ordinary checkout cannot start Gradle because gradle-wrapper.jar is missing and ignored.
- Adding the official Gradle 8.13 wrapper JAR alone to an isolated copy exposed launcher incompatibility: “no main manifest attribute”. Regenerate the bundle together.
- A separate Windows diagnostic copy used GradleWrapperMain with Gradle 8.13, JetBrains JDK 21 and Android SDK 36. Application source/build configuration was unchanged.
- 267 tests passed in debug and the same 267 passed in release, with no failures, errors or skips.
- Debug and minified release APKs assembled; the release artifact was unsigned. R8 reported the missing referenced ProGuard file.
- Lint failed with four NewApi errors for the Base64 calls at TypeConverters.kt:50 and :55, plus 16 warnings and one hint.
- No Android UI, installation, physical USB adapter or BMS testing was performed.

**Linux environment checked**

SSH works. Codex CLI 0.154.0 is installed at /home/spuddles/.local/bin/codex and is logged in with ChatGPT. A login shell resolves codex correctly. Java 21 is installed, and /home/spuddles/Android/Sdk includes android-36. The repository's committed daemon criteria specifically request JetBrains JDK 21; the system Java is Debian OpenJDK, so verify toolchain resolution rather than assuming that system Java satisfies those criteria. Linux builds have not yet been run.

**Protocol constraints**

The archived frame-04 schemas disagree with the encoder's final-field layout. ACK format, echoed counters, timeout/error responses and fixed frame assumptions need evidence from the actual JK-B2A20S20P/vendor application. Start hardware work with read-only captures, then validate a controlled write, readback and preservation of unchanged shared fields. Continue independent software work when hardware is unavailable and record hardware-dependent checks as outstanding.

**App handoff status**

The repository and development context are ready. The Windows app's available handoff destinations did not include fmb-dev-linux, and its handoff tool cannot move the calling task. No remote development task has been launched by this transfer.

To move the existing task, enable fmb-dev-linux under Settings > Connections and save /home/spuddles/GitHub/jk-bms-usb as a project for the matching GitHub repository. Then use the source task's location selector to choose fmb-dev-linux and Hand off. The app creates/reuses its own worktree for a task handoff. The prepared checkout and this branch remain available under the requested directory.

After the task is moved, resume with: “Continue development from docs/development-plan-2026-09-10.md and the Linux handoff note. Start with phase 1 and carry the software work forward through the plan, recording tests and hardware-dependent gaps.”

Official procedure: [remote connections and handoff](https://learn.chatgpt.com/docs/remote-connections#hand-off-a-chat-between-hosts).

## 13 September 2026 update

Phase 4 persistence and the individual-user diagnostic receiver are implemented. Read `JkBmsApp/BUILD_STATUS.md` for current checks and `diagnostics_server/README.md` for server operations. Build with `python3 scripts/build-diagnostics-app.py` on DeskyTop to retain the private upload configuration; ordinary builds have local-only diagnostics. Read incoming reports with `python3 scripts/read-diagnostics.py`. Credentials and server data live outside Git. Tailscale Funnel and the lingering systemd user service are enabled; the host must stay awake and online. Changes remain uncommitted. The next independent software package is phase 5 exports/Logs; physical BMS compatibility remains unverified.

## Version 1.1 software handoff

Phase 5 and the local software checks from Phase 6 are implemented. See [the checklist](software-completion.md) and [validation record](../JkBmsApp/BUILD_STATUS.md). The app exports saved history while disconnected. Room v3 retains runtime diagnostic bits and removes stored passwords. Export headers changed, so update existing importers. The release smoke build uses a test key. Hosted Windows and Linux CI passed on commit 2e1d5c3. Physical acceptance remains open.
