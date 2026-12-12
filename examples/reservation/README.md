# Два клиента и один товар
Два виртуальных потока ждут общий барьер. Каждый посылает HTTP-запрос на один сервис. База должна сохранить один резерв и нулевой остаток. Проверяются оба HTTP-результата и состояние двух таблиц.
   
Из корня проекта: ./mvnw "-Dtest=IntegrityTest#twoCustomersCompeteForOneItem" test
В Windows: mvnw.cmd "-Dtest=IntegrityTest#twoCustomersCompeteForOneItem" test
