# Как проверить поставку
1. Из каталога Aether выполните sha256sum -c SHA256SUMS. В Windows для отдельного файла используйте Get-FileHash -Algorithm SHA256.
2. Выполните java -jar distribution/aether-0.1.0.jar doctor.
3. Запустите готовый рецепт как описано в README. Откройте acceptance/report.html в браузере.
4. Проверьте 40 отдельных результатов в acceptance/windows и строки PostgreSQL-тестов в acceptance/windows/suite. Скрипт tools/report.py повторно строит HTML из этих данных.
5. Для воспроизведения серии выберите выделенную PostgreSQL 16 и JDK 21. В распакованном JUnit-проекте выполните Maven verify с параметрами -Daether.mode=baseline -Daether.repeats=20, сохраните target/runs отдельно. Затем повторите с -Daether.mode=durable. Первый набор намеренно завершает Maven с ошибкой утверждения, второй должен завершиться кодом 0. Сверьте условия срабатывания в каждой записи.
