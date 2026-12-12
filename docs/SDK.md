# Java API
Scenario describes a fresh isolated fixture. Supply a factory opening a new fixture for each experiment. Engine.replay closes it on success, interrupted execution and observation errors. Scenario.Step enumerates the four supported document operations. An adapter returns the observed phase and values. The runtime accounts for missing publication, replacement and read-back before issuing a business verdict. A connection failure is an environment error with UNKNOWN verdict.
   
The public interface in this release implements the document rule. Additional business observers can be exercised as JUnit integration tests. The transfer and reservation examples in IntegrityTest demonstrate independent durable observations. New property vocabularies currently require modifying the rule dispatch in the engine.

History validates a finite partial order. Required parent IDs must exist and cycles are rejected. The built-in recorder serializes observed operations and emits identity, actor, logical operation, attempt and predecessor. For the local document scenario, NOTE has no business effect. Shrinking replays its removal against the same fixture.

Eventual.check takes a duration, monotonic clock, observer health predicate, effect predicate and wait function. A broken observer yields UNKNOWN. Integration code should supply the application's contractual observation start and suitable sampling interval.

A custom assertion can use Engine.evaluate(steps, factory, observedRule). It receives an immutable observation history. Returning UNKNOWN or throwing from the observer cannot produce a passing run. Custom rules can operate on the supported operations without changing the engine. Adding new action types and exporting new rule families still requires extending the recipe format and exporter.

В рабочем дереве добавлен автономный наблюдатель LedgerCheck. Он принимает завершённый снимок проводок и проверяет число и сумму зачислений и списаний по одному ключу. Для check-ledger --snapshot examples/ledger/duplicate.json ожидается код 10. Повтор одного и того же ID строки классифицируется как недостаточность наблюдения. Файлы valid.json и duplicate.json содержат синтетические входные данные. Проверка этих файлов не заменяет эксперимент на банковском сервисе.

Во время поиска каждый опыт получает файл trial-N.progress.jsonl. Запись каждого завершённого наблюдения синхронизируется с диском до выполнения следующего действия. Команда recover --journal ПУТЬ проверяет нумерацию и возвращает завершённые записи и длину незавершённого хвоста. Повреждённая полная строка приводит к ошибке. Восстановленный журнал сам по себе не является основанием для успешного вердикта.
