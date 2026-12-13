# Aether 0.3.0. Протокол приёмки

Проверены два приложения на Java 21. В первом опубликованный заголовок должен сохраниться после перезапуска. Во втором API должно вернуть название в нормальной форме Unicode NFC. Оба приложения запускаются отдельными процессами и сохраняют данные в БД.

**Результат по ТЗ рабочей поставки — 14 из 14 испытаний.** На независимой Windows-машине каждый из двух экспортированных из Linux JUnit-тестов 20 раз выявил ошибку старой сборки и 20 раз прошёл на исправленной. Во всех 80 запусках есть бизнес-наблюдение и уникальный идентификатор.

Первоначальный релиз 1.0 остаётся открытым по AT02, AT05 и AT06. Матрица отражает разные предметные условия. [Первоначальная приёмка](ORIGINAL.md).

| Испытание | Что измерено | Данные |
| --- | --- | --- |
| Q01 · Чистая сборка и запуск CLI | Linux и Windows с PostgreSQL по 43/43. В Linux с SQLite прошли 42 проверки, одна предназначена для PostgreSQL. | [1](linux/postgresql-suite.json) · [2](linux/sqlite-suite.json) · [3](windows/native-suite.json) · [4](windows/environment.json) · [5](linux/cli.json) · [6](windows/native-cli.json) · [7](linux/compatibility.json) · [8](windows/unreachable.json) |
| Q02 · Самостоятельный поиск и контроли | После перезапуска получен Draft вместо Published. Для каталога получены две кодовые точки вместо U+00E9. Четыре контроля прошли. | [1](cases/document/search/search.json) · [2](cases/document/search/confirmation.json) · [3](cases/catalog/search/search.json) · [4](cases/catalog/search/confirmation.json) · [5](linux/service-controls.json) |
| Q03 · Доставка HTTP и замена процесса | HttpBoundaryTest выполнил фазы на loopback. В записях документа подтверждаются разные PID до и после замены. | [1](../../engine/src/test/java/io/aether/HttpBoundaryTest.java) · [2](linux/postgresql-suite.json) · [3](cases/document/search/confirmation.json) · [4](linux/service-controls.json) |
| Q04 · Сокращение действий и порядка | Удалён note. Для обоих сервисов испытаны бюджеты порядка 0, 1 и 64. Сохранены исходные действия, проверенные варианты и необходимые рёбра. | [1](comparison/reduction.json) · [2](cases/document/reduced/minimization.json) · [3](cases/catalog/reduced/minimization.json) |
| Q05 · Перенос Linux → Windows | 80 отдельных runId и полных наблюдений. XML содержит 40 ожидаемых отказов утверждения, 40 успехов, ноль ошибок исполнения и пропусков. | [1](cases/catalog/export-sha256.txt) · [2](cases/document/export-sha256.txt) · [3](windows/catalog-40.json) · [4](windows/document-40.json) · [5](windows/catalog-baseline.xml) · [6](windows/catalog-durable.xml) · [7](windows/document-baseline.xml) · [8](windows/document-durable.xml) |
| Q06 · Контракт внешнего адаптера | Проверены изолированные сессии, сброс, истёкший срок и повторное закрытие. Движок совпадает побайтно для обоих сервисов. | [1](linux/catalog-contract.json) · [2](linux/document-contract.json) · [3](../../docs/SERVICES.md) · [4](../../examples/services/catalog/pom.xml) · [5](../../examples/services/document/pom.xml) · [6](cases/catalog/identity.json) · [7](cases/document/identity.json) |
| Q07 · Неполные наблюдения и сроки | Отсутствующее наблюдение даёт 40. Ошибка процесса и зависание дают 30. Монотонный тест различает удовлетворение правила, просрочку и неизвестный исход. | [1](linux/service-controls.json) · [2](linux/model-controls.json) · [3](../../engine/src/test/java/io/aether/EventualTest.java) · [4](linux/stalled.json) · [5](windows/stalled.json) |
| Q08 · Форматы и совместимость | Старый рецепт документа дал 10 и 0. Шесть новых комплектов прошли JSON Schema. Отдельные контроли охватывают digest, версию, путь и цикл. | [1](linux/compatibility.json) · [2](linux/model-controls.json) · [3](linux/service-controls.json) · [4](../../engine/src/test/java/io/aether/HistoryTest.java) · [5](../../schemas/service/manifest.schema.json) |
| Q09 · Изоляция, авария и восстановление | Пять проверок FixtureOwnershipTest в общей сборке. При SIGINT сохранено последнее целое событие, хвост в пять байтов распознан, завершённая повреждённая запись дала 20. | [1](../../engine/src/test/java/io/aether/FixtureOwnershipTest.java) · [2](linux/postgresql-suite.json) · [3](linux/service-interrupt.json) · [4](linux/document-interrupt.json) · [5](windows/stalled.json) |
| Q10 · Бюджет целой группы и сравнение | Исполнено 101 опытов. Последний начат через 598.15 с. Поиск завершён через 600.09 с, полная группа с PostgreSQL завершилась через 619.422 с, пик группы 1099.0 МиБ. Сравнение содержит 60 отдельных запусков. | [1](windows/resource-group.json) · [2](windows/budget.json) · [3](windows/budget-cleanup.json) · [4](windows/budget-interruption.json) · [5](windows/stalled-resource.json) · [6](windows/stalled.json) · [7](windows/timeout-retest.json) · [8](comparison/plan.json) · [9](comparison/results.json) · [10](comparison/trial-evidence.zip) · [11](comparison/release-holdout-results.json) · [12](comparison/filibuster.md) |
| Q11 · Распакованная поставка и внешний контроль | В чистом каталоге с пробелами пройдены команды README. Оба экспортированных теста различили версии. Apache Commons Lang дал исключение в 3.12.0 и число 15 в 3.14.0. | [1](linux/package-smoke.json) · [2](linux/apache.json) · [3](linux/mutations.json) · [4](../../tools/smoke_release.py) · [5](../../tools/pack_release.py) |
| Q12 · Контрольные точки и восстановление | Интервал наблюдений 65.86 мин, наибольший разрыв 18.59 мин. Проверены 967 файлов и сборка из предыдущей копии с незакоммиченными изменениями. | [1](linux/checkpoints.json) · [2](linux/recovery.json) · [3](../../tools/checkpoint.py) · [4](../../tools/restore.py) |
| Q13 · Согласованность готовых снимков | Проверены снимки проводок, запасов и штатные операции исправленной фикстуры с отдельным чтением БД. Исходные AT02, AT05 и AT06 открыты. | [1](../../engine/src/test/java/io/aether/IntegrityTest.java) · [2](../../engine/src/test/java/io/aether/LedgerSnapshotIntegrationTest.java) · [3](../../engine/src/test/java/io/aether/ReservationSnapshotTest.java) · [4](linux/postgresql-suite.json) · [5](ORIGINAL.md) |
| Q14 · Коды CLI, запись и конфиденциальность | Два конкурентных экспорта вернули 0 и 20. В контролях проверено 25646 записей, совпадений двух синтетических маркеров ноль. | [1](linux/service-controls.json) · [2](linux/service-interrupt.json) · [3](linux/model-controls.json) · [4](linux/package-smoke.json) |

## Сравнение методов

Для каждого сервиса и метода использованы одни и те же десять seed, допустимые действия, глубина, бюджет и сервер PostgreSQL. Таблица показывает число подтверждений и медиану времени до подтверждения. Данные относятся к двум поставляемым примерам.

| Сервис | Поиск | Найдено | Медиана до подтверждения, с |
| --- | --- | ---: | ---: |
| document | guided | 10/10 | 7.59 |
| document | random | 10/10 | 7.72 |
| document | jqwik | 10/10 | 7.52 |
| catalog | guided | 10/10 | 7.40 |
| catalog | random | 10/10 | 7.36 |
| catalog | jqwik | 10/10 | 5.02 |

Отложенные греческие и корейские входы проверены отдельным адаптером на том же каталоге. Для численного сравнения Filibuster требовался совместимый HTTP-клиент. Приведена диагностика компиляции для проверенной версии. [Отложенные входы](comparison/release-holdout-plan.json) · [Filibuster](comparison/filibuster.md).

## Размер и повтор проверки

В репозитории 3 490 физических строк в 64 файлах Java, включая тесты, примеры и шаблоны JUnit. В основном коде движка и SDK 2 237 строк. Для четырёх зафиксированных компонентов ReleaseGate тем же историческим отчётом учтено 12 428 строк основного и тестового Java-кода. Эта выборка и два приложения Aether не дают оснований объявлять одно из решений сильнее другого. [Подсчёт и ревизии компонентов](linux/source-size.json) · [Сравнение с ReleaseGate](comparison/releasegate.md).

Из корня распакованной поставки выполните `python tools/audit_release.py`. Скрипт проверит первичные XML, 80 наблюдений, совпадение файлов между машинами, данные сравнительных серий и интервалы сохранения. Первичные отчёты чистых сборок находятся в [Linux XML](linux/native-xml/) и [Windows XML](windows/native-xml/). XML Windows очищен от системных свойств и вывода терминала. Имена тестов, результаты утверждений и счётчики сохранены. [Машиночитаемый индекс](index.json).

Хеш исполняемого JAR — `4931b9529531f4c0c725034eeee5c77482018c4c14af78057f79c4ef60c66a04`. Встроенный протокол распаковки получен перед добавлением итоговых документов. Результат повторной проверки точного ZIP с его полным SHA-256 прилагается к релизу отдельным файлом.
