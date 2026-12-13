# Aether

Aether находит последовательность действий, при которой Java-сервис нарушает заданное правило, и превращает её в регрессионный тест на JUnit 5. Инженер описывает правило и допустимые действия. Aether запускает приложение, проверяет результат через HTTP и SQL, сокращает сценарий и экспортирует отдельный Maven-проект. Тест можно запустить на другой машине и добавить в CI.

## Что проверяют готовые примеры

| Сценарий | Как проявляется дефект | Что подтверждает исправление |
| --- | --- | --- |
| Заголовок документа после перезапуска | Сервис подтверждает запись `Published`, но после перезапуска возвращает `Draft`. | Новый процесс читает `Published`. Ответ API совпадает с записью в БД. |
| Нормализация названия в каталоге | API возвращает `e` и отдельное ударение — две кодовые точки вместо ожидаемого `é`. | API возвращает название в нормальной форме NFC — одну кодовую точку `U+00E9`. |

Оба теста экспортированы на Linux и запущены на отдельной Windows-машине с PostgreSQL. На исходных версиях они воспроизвели дефекты в 40 из 40 запусков. На исправленных версиях прошли все 40 запусков. [Протокол и исходные измерения](acceptance/services/STATUS.md).

## Первый запуск

Скачайте архив, распакуйте его и перейдите в каталог `Aether`. Для этого примера достаточно Java 21. Команда одинакова для Linux и Windows. Пример использует временную базу SQLite. [Скачать Aether 0.3.0](https://github.com/qa-automation-engineering/Aether/releases/download/v0.3.0/Aether_0.3.0.zip).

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

При подтверждённом нарушении правила команда `explore` возвращает код 10. Минимизация и экспорт возвращают 0. На исходной версии приложения Maven завершится с ошибкой бизнес-утверждения, на исправленной тест пройдёт. В target/runs записаны фактические данные каждого исполнения, в target/surefire-reports — результат JUnit. Первый запуск Maven загружает тестовые зависимости. С заранее заполненным кешем добавьте -o.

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

Готовый пример использует PostgreSQL при заданных AETHER_PG_URL, AETHER_PG_USER и AETHER_PG_PASSWORD. URL содержит адрес 127.0.0.1, порт и имя выделенной тестовой БД. Кратковременный кластер можно поднять с помощью tools/with_postgres.py. После аварии команда `fixtures` показывает зарегистрированные тестовые окружения, а `cleanup-fixture --id <id>` очищает выбранное окружение с проверкой владельца.

## Если запуск завершился с ошибкой

| Что вы видите | Что проверить |
| --- | --- |
| Java сообщает, что версия классов не поддерживается | Выполните `java -version`. В PATH должен быть JDK 21. |
| Код 20 при повторном экспорте | Укажите новый каталог. При ошибке digest возьмите исходный ZIP и сверьте SHA256SUMS. |
| Код 30 при подключении PostgreSQL | Сверьте порт и имя выделенной базы, выполните doctor с той же конфигурацией. Для первого запуска через SQLite откройте терминал без AETHER_PG_URL. |
| Код 40 | Откройте result.json и проверьте execution и последнее наблюдение. Данных оказалось недостаточно для вывода о регрессии. |
| Прерванный поиск | CLI печатает путь к частичному журналу. Команды recover, fixtures и cleanup-fixture описаны в [руководстве](docs/SERVICES.md). |

## Подключение своего сервиса

Адаптер описывает доступные действия и то, как проверить результат через API и БД. В комплекте есть два адаптера, их исходный код и контрактные тесты. [Руководство по SDK](docs/SERVICES.md) · [Пример адаптера каталога](examples/services/catalog/src/main/java/example/CatalogAdapter.java).

## Совместимость

Aether 0.3.0 поддерживает Java 21, SQLite и PostgreSQL 16. Для локальных Java-моделей доступны команды `model`. [Руководство по моделям](docs/MODELS.md) · [Лицензия Apache 2.0](LICENSE).
