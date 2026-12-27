# Contributing to Hestia

Welcome to Hestia! This repository is an academic monorepo built for the TUM thesis projects under the ls1intum organization.

## Who Contributes

Hestia is developed by the team of the chair and by students who work on it in a thesis, project or course at TUM. We do not take outside contributions at the moment: please do not ask to be assigned to an issue, and we will not review pull requests from outside the team. You are welcome to report bugs or ask questions in an issue. Security problems go to a private advisory, see `SECURITY.md`.

## Development Workflow

1. **Branching**: Use feature branches off `main` (e.g., `feat/workshopper-feature`, `fix/learninggoalhub-bug`).
2. **Pull Requests**: Open a PR against `main`. Ensure all CI checks (tests, builds) pass before requesting review.
3. **Commit Messages**: Follow standard conventional commits.
4. **Code Quality**: Keep tests updated. Do not commit secrets, student data (PII), or copyrighted materials.
5. **Review of agent-written pull requests**: Much of the code here is written by AI coding agents. The maintainer reviews every such pull request before it is merged. A GitHub approval is not possible for these pull requests, because the agents open them under the maintainer's own account and GitHub does not let an author approve their own pull request. In addition, every such pull request gets an independent second review by an agent that starts in a fresh context, without the context of the agent that wrote the change. A pull request is merged only after both reviews and with the maintainer's explicit OK.

## Releases

Hestia uses [Semantic Versioning](https://semver.org) with tags `vX.Y.Z`. Before 1.0.0:

- **Minor version:** `feat`, and a breaking change (`!`). House rule: a change to a model or prompt and a database schema change are typed `feat` too, even when they fix something.
- **Patch version:** `fix`, `perf`, `revert`, `build` (dependencies) and `ci`.
- **No release on their own:** `docs`, `refactor`, `test` and `chore`. They do not appear in the changelog.

1. **Changelog.** Every pull request is squash-merged with its title as the commit message, so the title must be a Conventional Commit (the `pr title` check tests it). The maintainer corrects a title before merging. The title becomes the line in `CHANGELOG.md`. release-please (`.github/workflows/release-please.yml`) keeps a release pull request open on `main` that collects these lines and raises `version.txt` and `CITATION.cff`.
2. **Release pull request.** When a release makes sense, close and reopen the release pull request so its checks run, then merge it. release-please updates the pull request after every merge to `main` without running the checks, so close and reopen it right before merging, not earlier. This creates the tag and a draft GitHub release.
3. **Release notes.** Before publishing the draft, add by hand:
   - *Highlights for lecturers* (three to five lines).
   - *Upgrade notes*: what an administrator must do to upgrade, as numbered steps (new or changed configuration, manual steps, the order of steps). **Required** whenever the release contains a breaking change (`!`) or a database migration that is not backwards compatible; then also say whether the previous release can still run after the upgrade and how to go back (see the operations manual: a restore from a dump loses all data written after the dump). Otherwise write "None".
   - *Models and prompts* (changed model IDs or prompt files).
   - *Privacy* (new personal data, purposes or recipients, if any).
   - *Security*: the security vulnerabilities this release fixes, marked as such, with a severity and the advisory or CVE ID if there is one. Name a vulnerability only after its fix is merged, describe the impact, not how to exploit it, and give no proof of concept. A vulnerability whose advisory is still private stays out until the advisory is published (`SECURITY.md`).

   No personal data and no infrastructure internals (see the list below).
4. **Staging first.** `main` deploys to Staging on every merge. Check the release there before publishing.
5. **Publish.** Publishing the draft builds the images with the release tag, attaches an SBOM per image and deploys to Production after the environment's reviewer approves.
6. **Rollback.** Run `hestia-cicd.yml` manually ("Run workflow"): under "Use workflow from" choose the previous release tag (e.g. `v0.0.2`), environment Production, and that tag again as image tag (`gh workflow run "hestia CI/CD" --ref v0.0.2 -f environment=Production -f image-tag=v0.0.2`). A Production run with any other image tag, or from another ref, fails at once in the job `release-gate`: every Production deploy is a published release. This way the run tests and deploys that release's code and configuration, not `main`'s. The landing page has its own workflow (`landing-page-cicd.yml`); roll it back the same way if needed. The run scans the old image again, so a critical vulnerability found since that release blocks the rollback too. A database migration is not rolled back: fix forward or restore the database backup (a restore loses all data written after the backup was taken).

Schema changes follow expand and contract, so the previous release still runs on the new schema.

## One-Time Clone Setup

Enable the repo's pre-commit guard (secret scan + binary file guard) once per clone:

```bash
git config core.hooksPath .githooks
```

The hook requires [gitleaks](https://github.com/gitleaks/gitleaks) (e.g. `brew install gitleaks`). CI runs the same checks on every pull request, so enabling the hook locally saves you a failed PR check. If you deliberately need to add a binary file (e.g. a favicon or a synthetic test fixture), add its exact path to `.githooks/binary-allowlist` in the same commit.

## Local Setup

The three apps share one Spring Boot server in `server/` (modules `materials`, `teaching` and `assessment` for LearningGoalHub, Workshopper and ExamLense) and one Postgres; each app keeps its own React client in `apps/<app>/client`.

```bash
docker compose up -d            # the Postgres for local development (compose.yaml)
./gradlew testAll               # all server tests (needs Docker for Testcontainers)
./gradlew :server:bootRun       # the server on http://localhost:8080
```

While you work on the server, keep a second terminal open with `./gradlew -t :server:reload`: it recompiles on every save, and the running `bootRun` restarts itself with the new classes (Spring Boot DevTools, only in development). For one test class instead of all, use `./gradlew :server:test --tests '*CourseMembersIT'`.

A new test that needs the whole server extends `HestiaIntegrationTest` (in `materials` `MaterialsTestBase`, in `assessment` `AbstractIntegrationTest`) without its own properties or mocks where possible: every different setup starts the server once more, several seconds each time.

Before pushing, `scripts/ci-local.sh` runs the tests the CI needs green before it deploys (deploy preflight, server tests, client tests; `--e2e` adds the LearningGoalHub browser tests).

See the `README.md` (or `AGENTS.md`) in each `apps/` directory for how to run and test that app's client and what its module does.

## Planning Work: Issues

These rules apply to everyone, people and AI agents alike.

All planned work lives in the [GitHub Issues](https://github.com/ls1intum/hestia/issues) of this repository: bugs, follow-ups from reviews, features and open questions. There is no backlog or to-do file in the repository.

- **One issue per task.** Short title in the imperative ("Show review marks in LearningGoalHub"). Body: *Problem* (what is wrong or missing, with file paths), *Proposal* (if there is one), *Done when* (how to tell it is finished).
- **Search first** (`gh issue list --search "…" --state all`) and comment on an existing issue instead of opening a duplicate.
- **Labels:** one type (`bug`, `enhancement`, `documentation`, `question`), one or more areas (`app:examlense`, `app:learninggoalhub`, `app:workshopper`, `module:core`, `module:ai`, `infra`), and where it fits `good first issue`, `thesis-candidate` (big enough for a thesis or project) or `decision-needed` (a maintainer has to decide before anyone builds it).
- **Board:** every issue goes onto the project board [Hestia](https://github.com/orgs/ls1intum/projects/142) (`gh project item-add 142 --owner ls1intum --url <issue-url>`). Status: *Ideas* (an idea, or `decision-needed`), *Ready* (clear enough to start), *In progress* (someone works on it; assign yourself), *Done*.
- **Link the pull request** with `Closes #<number>` in its description, so the issue closes on merge. Close an issue you will not do with a one-line reason.
- **Small leftovers** that come up in a review go into one issue per topic, not into code comments.

### What never goes into an issue, pull request, commit or document here

This repository is public. The following stays out of it, also in rewritten or shortened form:

1. **Open security vulnerabilities**: anything an outsider could exploit, such as missing login or role checks, ways around a check, missing rate limits, injection, or data that leaks to the wrong user. Report them as a draft [security advisory](https://github.com/ls1intum/hestia/security/advisories) (see `SECURITY.md`); maintainers add the people who work on the fix, and the advisory is published once the fix is merged. A pull request that fixes one describes the change, not how to exploit it.
2. **Personal data**: names, e-mail addresses or phone numbers of people outside the core team (lecturers, partners, students, study participants), and who said what in a meeting. Write "lecturers asked for X", not who asked.
3. **Partners' material**: lecture slides, scripts, exams, submissions or evaluation results, and quotes from them. Test fixtures are synthetic or freely licensed.
4. **Infrastructure internals**: host names other than the public URLs, IP addresses, VM names, access paths, VPN details, tickets with the IT department.
5. **Secrets** of any kind, also expired or revoked ones.
6. **Research and funding strategy**: unpublished paper plans, grant applications, collaboration talks, and priorities tied to people.
7. **Local details**: local paths, user names, machine names.

If you are not sure whether something may be public, do not post it and ask a maintainer first.

Thank you for contributing!
