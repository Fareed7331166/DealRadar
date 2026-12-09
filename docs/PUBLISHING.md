# Publishing this repository to GitHub

The project was committed locally (branch `main`) but could not be pushed from the authoring session, because the session had no
working GitHub credentials. To put it on your GitHub account, run one of these from the project root.

## With the GitHub CLI

```bash
gh auth login                                   # once, if you aren't signed in
gh repo create DealRadar --private --source=. --remote=origin --push
```

## With plain git

1. Create an empty repository named `DealRadar` on github.com (no README, no .gitignore, no licence).
2. Then:

```bash
git remote add origin https://github.com/<your-username>/DealRadar.git     # or the SSH URL
git push -u origin main
```

## If you start from the zip instead

```bash
unzip DealRadar-source.zip && cd DealRadar
git init -b main && git add -A && git commit -m "Initial commit"
# then either of the two flows above
```

Pick a licence before making the repository public; none is included.
