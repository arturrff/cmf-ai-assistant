# Сборка APK через GitHub

1. Создай пустой репозиторий GitHub.
2. Загрузи в корень репозитория ВСЁ содержимое этой папки: `.github`, `phone`, `watch`, `README_RU.md`, `BUILD_ON_GITHUB_RU.md`.
3. Убедись, что `.github/workflows/android-apk.yml` попал в репозиторий.
4. Открой вкладку Actions → `Build Android APK` → Run workflow.
5. После завершения открой запуск и скачай Artifact `CMF-AI-Assistant-phone-debug-apk`.
6. Распакуй Artifact — внутри `app-debug.apk`.

Эта сборка создаёт APK для телефона. Watch-код присутствует в репозитории, но отдельный пакет для часов этим workflow пока не собирается.
