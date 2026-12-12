# Повторить проверки сборки

Из корня проекта, JDK 21 и Python 3.11+:

```sh
./mvnw verify
python3 tools/verify_models.py target/aether-0.2.0.jar target/acceptance-run
python3 tools/check-interrupt.py target/aether-0.2.0.jar target/interrupt-run
```

Для отдельной серии на машине B распакуйте examples/editor-model/portable-regression.zip, установите JDK 21 и Maven 3.9.16. Для первого заполнения кеша запустите Maven verify в каталоге regression. На исходной версии редактора ожидается одна ошибка утверждения. Затем выполните следующую команду из корня исходников Aether, подставив пути к распакованным файлам и новому каталогу результата. Все последующие проверки используют автономный режим Maven.

```sh
python3 tools/repeat_export.py /path/to/regression /path/to/corrected-model.jar /path/to/new-results
```

Для измерения ресурсов на Windows нужны PostgreSQL 16, JDK 21 в JAVA_HOME и собранный JAR в target. Из корня проекта выполняется одна команда PowerShell. Выберите новые пути для протокола и временного каталога. Средство ограничивает общую выделенную память дочернего дерева и его процессорную маску, создаёт и останавливает отдельный локальный кластер PostgreSQL и сохраняет все результаты.

```powershell
python tools/measure_windows.py resource.json 300 powershell.exe -NoProfile -File tools/measure_document.ps1 -Work measured-fixture -PgBin "C:\Program Files\PostgreSQL\16\bin"
```

Число воспроизведений редактора, условия приёмки банковского сервиса и измерения ресурсоёмкости документной фикстуры относятся к разным опытам. В протоколе для каждого указан свой сценарий.

В архиве с исходниками source.bundle содержит автономную историю Git. Чтобы получить рабочий репозиторий в новом каталоге, выполните `git clone source.bundle aether-source`. Готовый исполняемый JAR находится в distribution исходного архива. Для нового пакета из рабочего репозитория используйте `python tools/package.py ../Aether.zip --git-bundle`. Корневой SHA256SUMS охватывает и source.bundle.
