#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

REPO_NAME="${1:-lumacam-android}"

if ! command -v git >/dev/null 2>&1 || ! command -v gh >/dev/null 2>&1; then
  echo "Install dulu: pkg install git gh -y"
  exit 1
fi
if ! gh auth status >/dev/null 2>&1; then
  echo "Login GitHub dulu dengan: gh auth login"
  exit 1
fi

if [ ! -f settings.gradle.kts ] || [ ! -f app/build.gradle.kts ]; then
  echo "Jalankan script dari folder utama proyek LumaCam."
  exit 1
fi

git init
git add .
if ! git diff --cached --quiet; then
  git commit -m "Create LumaCam Android camera app"
fi
git branch -M main

echo "Membuat repository GitHub: ${REPO_NAME}"
gh repo create "$REPO_NAME" --public --source=. --remote=origin --push

echo
echo "Selesai. Buka tab Actions di repository GitHub untuk melihat proses build APK."
