# Notes for agents

## Branches

1. Start each piece of work on a new branch from an up-to-date `main`.
2. Check that the unit tests pass before merging. If you can't run them yourself, run the "Training app APK" workflow on the branch with the walkthrough off.
3. Merge it back into `main`, then delete the branch, both locally and on GitHub.
4. The workflow runs by itself only on `main`, so finish related work before pushing there. Then see that the whole run passes, including the emulator walkthrough, and look at the screenshots of any screens you changed. Only then give Jon the APK. Fix a failure straight away.

If a change is risky, or Jon wants to try it first, run the whole workflow on the branch before merging.

Don't stack branches on each other or leave finished ones behind.

## Tests

Keep them simple.
