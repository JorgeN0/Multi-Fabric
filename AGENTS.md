# Instructions for coding agents

More than one agent may work on this project at once, each on its own branch in its own folder.

## Before you start

- Read `multifabric/docs/DESIGN.md` for the rules and `multifabric/docs/PLAN.md` for the plan and what is done.
- Work only on the task you were given. If it needs a decision that `PLAN.md` lists as open, stop and ask.

## Staying out of each other's way

- Change only the files or module your task names. If you need to change anything else, stop and say what and why.
- `multifabric/common` is used by every other module. Change it only if your task says so.
- Put new tests in new files.
- Do not edit `PLAN.md`, `DESIGN.md` or a README unless your task says so. Put suggested edits in your report.
- Do not switch branches, merge, rebase, or touch another agent's branch or folder.

## Git

- Commit to your own branch, locally. Never push and never open a pull request. The owner reviews all work and pushes it.
- Never commit secrets, `.env` files, or anything under `run/`.

## Code

- Run Gradle from `multifabric/` with JDK 25. `common` and `coordinator` must still target Java 17.
- `common` and `coordinator` contain no Minecraft code.
- For a bug fix, write a test that fails first, then fix it.
- Keep code simple, and write comments for someone reading it for the first time.
- Do not copy code from GPL projects, including Storia and MultiPaper's server patches. `PLAN.md` lists what may be reused and how.
- Do not accept the Minecraft EULA. The owner does that.

## When you finish

Run `./gradlew build`, then report:

1. What you wrote, file by file, in a sensible order to review.
2. Why each part is needed.
3. How it works, and how you tested it, including anything that failed or that you did not check.
