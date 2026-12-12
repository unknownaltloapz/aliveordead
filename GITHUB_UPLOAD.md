# Upload AliveOrDead to GitHub

## 1. Create an empty GitHub repository

On GitHub, create a new repository named `aliveordie`. Do not initialize it with a README, license, or `.gitignore`, because this project already contains those files.

## 2. Open a terminal in the project folder

Extract this ZIP, then open PowerShell or Command Prompt inside the `aliveordie` folder (the folder containing `build.gradle`).

## 3. Run these commands

Replace the URL with the HTTPS URL of your own GitHub repository:

```bash
git init
git add .
git commit -m "Initial commit - AliveOrDead 0.0.1"
git branch -M main
git remote add origin https://github.com/USERNAME/REPOSITORY.git
git push -u origin main
```

## If `origin` already exists

Use this command instead of `git remote add origin ...`:

```bash
git remote set-url origin https://github.com/USERNAME/REPOSITORY.git
```

Then run:

```bash
git push -u origin main
```

GitHub may ask you to authenticate. Complete the sign-in prompt in your browser or use the Git credential manager; do not put a password or access token directly into the command.

## 4. Download the built plugin JAR

After the push, GitHub Actions starts the `Build` workflow automatically. Open the repository on GitHub, select **Actions**, open the latest successful **Build** run, and download the `AliveOrDead-0.0.1` artifact. It contains `AliveOrDead-0.0.1.jar`.
