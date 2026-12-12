# Повтор принятого перевода
В отдельной тестовой схеме создаются два счёта и запись перевода. Тест отправляет запрос, получает подтверждение, останавливает собственный процесс приложения, поднимает его с прежней БД и повторяет запрос. Итог проверяет отдельное JDBC-соединение. Для ключа K ожидается одна запись и остатки 90 000 и 10 000 копеек.
   
Из корня проекта: ./mvnw "-Dtest=IntegrityTest#acceptedTransferSurvivesRestartAndRepeatedSubmission" test
В Windows: mvnw.cmd "-Dtest=IntegrityTest#acceptedTransferSurvivesRestartAndRepeatedSubmission" test
