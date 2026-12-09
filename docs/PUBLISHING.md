# Getting these changes into your GitHub repository

> **Status:** this page is historical. The ads work reached `main` through pull requests #1 and #2 on `Fareed7331166/DealRadar`, and the Firebase backend work is
> on the branch `claude/firebase-backend`. The patch-and-zip steps below are only needed if a session cannot push (for example, the Claude GitHub App is not installed on the repository).

The repository already lives at `Fareed7331166/DealRadar`. The ads / monetization work was made on top of your latest commit (`2c51eed`,
"misc") on a branch called `claude/ads-monetization`, but it could not be pushed from the authoring session: the Claude GitHub App is not
installed on that repository, so the push was refused. Pick one of these.

## A. Apply the patch (keeps history)

From your clone, on `main` at `2c51eed`:

```bash
git checkout -b claude/ads-monetization
git am path/to/0001-ads-monetization.patch      # applies the commit as it was made
git push -u origin claude/ads-monetization
```

If `git am` complains (for example about line endings on Windows), use `git apply --3way` and commit yourself:

```bash
git config core.autocrlf false                  # or keep yours, but then expect "CRLF will be replaced" warnings
git apply --3way path/to/0001-ads-monetization.patch
git add -A && git commit -m "Add ads (Boost), ad balance, revenue report and monetization docs"
```

## B. Copy the files from the zip

Unzip `DealRadar-ads-source.zip` over your working copy (it contains the whole project, without build output or `.git`), review with
`git status` / `git diff`, then commit.

## C. Let Claude push next time

Install the Claude GitHub App on the repository (GitHub → Settings → Applications, or the install link Claude gives you) and start a new
session with this repository attached.

Pick a licence before making the repository public; none is included.
