# Aether

Aether превращает функциональную регрессию Java-сервиса в самостоятельный JUnit-тест. Инженер задаёт допустимые действия и правило. Aether запускает приложение в отдельном процессе, проверяет ответ через HTTP и состояние БД, сокращает историю, затем экспортирует тест с обеими версиями приложения. Тот же тест можно перенести на другую машину и включить в CI.

**Версия 0.3.0 · Java 21 · PostgreSQL 16 или SQLite.** Два готовых примера проверяют сохранность заголовка после перезапуска Spring-сервиса и нормализацию Unicode при чтении записи каталога. [Протокол приёмки и исходные измерения](acceptance/services/STATUS.md) · [Техническое задание](docs/REQUIREMENTS_RU.md) · [Подключение своего сервиса](docs/SERVICES.md).

## Первый запуск

Скачайте Aether_0.3.0.zip, распакуйте и откройте каталог Aether. [Загрузить релиз](https://github.com/qa-automation-engineering/Aether/releases/tag/v0.3.0). Команда одинакова для Linux и Windows. Для этого примера достаточно Java 21. Aether сам создаст временную SQLite и запустит процесс на loopback.

```sh
java -jar distribution/aether-0.3.0.jar replay --config distribution/services/catalog/service.json --case examples/services/catalog/confirmed --mode durable
```

Ожидаются COMPLETED и SATISFIED с кодом 0. Замените durable на baseline. В полученном JSON появятся ожидаемое U+00E9 и фактическое U+0065 U+0301, код будет 10. В обоих случаях надпись выглядит как «é». Правило проверяет реальные кодовые точки ответа API и подтверждает наличие исходной записи отдельным SQL-запросом.

## Найти ошибку и получить свой тест

На Linux выполните команды ниже. Для каждого результата выберите новый каталог. Команды используют дистрибутив из ZIP. Если вы клонировали только исходники, сначала выполните шаги сборки.

```sh
./aether doctor --config distribution/services/catalog/service.json
./aether explore --config distribution/services/catalog/service.json --seed 17 --max 12 --out run
./aether minimize --config distribution/services/catalog/service.json --case run/finding --out reduced
./aether export-junit --config distribution/services/catalog/service.json --case reduced --out exported
cd exported
./mvnw verify -Daether.mode=durable
./mvnw verify -Daether.mode=baseline
```

В PowerShell из корня ZIP используется тот же порядок.

```powershell
$config = 'distribution/services/catalog/service.json'
.\aether.cmd doctor --config $config
.\aether.cmd explore --config $config --seed 17 --max 12 --out run
.\aether.cmd minimize --config $config --case run/finding --out reduced
.\aether.cmd export-junit --config $config --case reduced --out exported
Set-Location exported
.\mvnw.cmd verify '-Daether.mode=durable'
.\mvnw.cmd verify '-Daether.mode=baseline'
```

При обнаружении ошибки explore возвращает 10. Минимизация и экспорт возвращают 0. На исходной версии приложения Maven завершится с ошибкой бизнес-утверждения, на исправленной тест пройдёт. В target/runs записаны фактические данные каждого исполнения, в target/surefire-reports — результат JUnit. Первый запуск Maven загружает тестовые зависимости. С заранее заполненным кешем добавьте -o.

## Что входит в комплект

| Компонент | Назначение |
| --- | --- |
| distribution/aether-0.3.0.jar | CLI, исполнитель тестов и встроенные зависимости. |
| distribution/services | Публичный SDK, два подключаемых адаптера и старые и исправленные JAR приложений. |
| examples/services | Исходники, проверенные находки и два автономных проекта portable-regression.zip в архиве релиза. Каждый можно распаковать отдельно и сразу запускать Maven. |
| docs/SERVICES.md, schemas/service | Контракт Java SDK, форматы рецептов и доказательств, повтор после прерывания. |
| acceptance/services | Матрица приёмки, XML тестов, данные экспериментов, замеры на двух ОС. |
| examples/commons-lang | Контроль на опубликованном Apache Commons Lang. Для +0xF старая версия выбрасывает исключение, исправленная возвращает 15. |

## Сборка из исходников

Нужны JDK 21, Maven Wrapper и Python 3.11+ для упаковки примеров. Исполняемые файлы java, javac и jar должны быть в PATH. Следующие команды выполняются из корня репозитория. В Windows используйте mvnw.cmd и python.

```sh
./mvnw -B -ntp verify
python3 tools/build_services.py target/aether-0.3.0.jar distribution/services
python3 tools/normalize_runtime.py target/aether-0.3.0.jar distribution/aether-0.3.0.jar
```

Готовый пример использует PostgreSQL при заданных AETHER_PG_URL, AETHER_PG_USER и AETHER_PG_PASSWORD. URL содержит адрес 127.0.0.1, порт и имя выделенной тестовой БД. Кратковременный кластер можно поднять с помощью tools/with_postgres.py. Команды fixtures и cleanup-fixture убирают ресурсы после аварии с проверкой владельца.

## Если запуск завершился с ошибкой

| Что вы видите | Что проверить |
| --- | --- |
| Java сообщает, что версия классов не поддерживается | Выполните `java -version`. В PATH должен быть JDK 21. |
| Код 20 при повторном экспорте | Укажите новый каталог. При ошибке digest возьмите исходный ZIP и сверьте SHA256SUMS. |
| Код 30 при подключении PostgreSQL | Сверьте порт и имя выделенной базы, выполните doctor с той же конфигурацией. Для первого запуска через SQLite откройте терминал без AETHER_PG_URL. |
| Код 40 | Откройте result.json и проверьте execution и последнее наблюдение. Данных оказалось недостаточно для вывода о регрессии. |
| Прерванный поиск | CLI печатает путь к частичному журналу. Команды recover, fixtures и cleanup-fixture описаны в [руководстве](docs/SERVICES.md). |

## Совместимость и ограничения

Сохранены команды model для локальных Java-моделей, прежний сценарий документа, чтение журналов и проверка завершённых снимков проводок. Исторические серии приёмки относятся к своим версиям. Рабочая поставка 0.3.0 проверяет два прикладных сервиса. Условия исходной версии 1.0 для переводов и резервирования учитываются отдельно. [Локальные модели](docs/MODELS.md) · [Матрица исходного ТЗ](acceptance/services/ORIGINAL.md) · [Лицензия Apache-2.0](LICENSE).
