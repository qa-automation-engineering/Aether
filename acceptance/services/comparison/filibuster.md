# Совместимость HTTP-клиента

В проверке использованы cloud.filibuster:instrumentation:3.0.2, SHA-256 079aed5b7926ed05e27d743f9ac3d7ef1f025160035708e719b5ece169651f63, и com.linecorp.armeria:armeria:1.14.0 из Maven Central. На Windows с JDK 21 извлечены публичные сигнатуры FilibusterDecoratingHttpClient. Конструктор с одним параметром принимает com.linecorp.armeria.client.HttpClient. Исполнитель Aether обращается к локальному сервису через java.net.http.HttpClient.

Компиляционная проба с обоими JAR попыталась передать реальный тип клиента Aether декоратору Filibuster. Команда javac -classpath "armeria.jar;filibuster.jar" ClientCompatibility.java завершилась кодом 1. Диагностика компилятора приведена ниже.

```text
incompatible types: java.net.http.HttpClient cannot be converted to com.linecorp.armeria.client.HttpClient
```

Замена клиента изменила бы измеряемый HTTP-путь, а замена процесса и проверка формы Unicode требуют прикладного наблюдателя. Поэтому для этой конфигурации численную оценку Filibuster не выставляли. Проба относится к штатному декоратору указанной версии. Документация проекта и API: https://www.filibuster.cloud/open-source и https://filibuster-testing.github.io/filibuster-java-instrumentation/javadoc/.
