ЗАГЛУШКА google-services.json — ЗАМЕНИТЕ ЕЁ СВОИМ ФАЙЛОМ
1. Откройте https://console.firebase.google.com и создайте проект.
2. Добавьте Android-приложение с package name: com.melnikgames.rave
3. Скачайте google-services.json и положите его в папку app/ (замените заглушку).
4. Authentication -> Sign-in method -> включите "Anonymous" (Анонимный вход).
5. Realtime Database -> Create Database -> вкладка "Rules" -> вставьте
   содержимое файла firebase_rules.json из корня проекта -> Publish.
   (ВАЖНО: правила обновились — в них добавлен раздел profiles.)
6. Синхронизируйте Gradle в AndroidIDE и соберите проект.
