# Проверка поставки 0.3.0

Из каталога Aether сверьте SHA256SUMS. На Linux работает sha256sum -c SHA256SUMS. В PowerShell для одного файла используйте Get-FileHash -Algorithm SHA256. Команды полного цикла есть в README.md.

Первый пользовательский тест запускается командой java -jar distribution/aether-0.3.0.jar replay --config distribution/services/catalog/service.json --case examples/services/catalog/confirmed --mode durable. Результат SATISFIED, код 0. На baseline ожидается расхождение кодовых точек и код 10.

Сводка по этой версии находится в services/STATUS.md. Тесты документа и каталога из ZIP поставки независимо запускаются через Maven Wrapper. Для повтора серии используйте -Daether.repeats=20 отдельно для baseline и durable. В каждом повторе создаются новые JVM сервиса и рабочего процесса, БД или схема и уникальная запись.

Протоколы версий 0.1.0, 0.2.0 и 0.2.1 хранятся в остальных каталогах acceptance.
