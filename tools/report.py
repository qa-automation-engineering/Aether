"""Build an offline evidence report from test output in the distribution."""
import csv,html,json,re,pathlib
root=pathlib.Path(__file__).resolve().parents[1]
accept=root/'acceptance'
stats=json.loads((accept/'windows/environment.json').read_text())
metrics=json.loads((root/'benchmarks/document-comparison/results.json').read_text())
def tests(folder):
    counts=[re.search(r'Tests run: (\d+), Failures: (\d+), Errors: (\d+), Skipped: (\d+)',p.read_text()) for p in folder.glob('io.aether.*.txt')]
    return tuple(sum(int(m[i]) for m in counts) for i in (1,2,3,4))
def row(*cols): return '<tr>'+''.join('<td>'+html.escape(str(c))+'</td>' for c in cols)+'</tr>'
body='''<!doctype html><html lang="ru"><meta charset="utf-8"><title>Aether — результаты испытаний</title><style>
body{max-width:870px;margin:44px auto;padding:0 24px;font:17px/1.5 system-ui;color:#18343c}h1,h2{line-height:1.2;color:#154d43}h2{font-size:23px;margin-top:30px}table{border-collapse:collapse;width:100%;font-size:16px}th,td{text-align:left;padding:9px;border-bottom:1px solid #ccdcd6}th{background:#e6f2ec}aside{background:#ecf2f7;padding:14px 18px}a{color:#175b54}code{overflow-wrap:anywhere}</style>
<h1>Aether 0.1.0</h1><p>Протокол воспроизведения ошибки и независимых интеграционных испытаний.</p>
<aside>Обнаруженная ошибка — потеря заголовка документа после подтверждения публикации и перезапуска процесса. Демонстрационный сервис запускается на Spring Boot. На втором компьютере используется PostgreSQL 16.11.</aside>
<h2>Экспортированный JUnit-тест на второй машине</h2><table><tr><th>Реализация</th><th>Результат проверки</th><th>Количество</th><th>Код Maven</th></tr>'''
for mode,title in [('baseline','Исходная'),('durable','Исправленная')]:
    for outcome,n in stats[mode]['results'].items():body+=row(title,outcome,n,stats[mode]['mavenExit'])
body+='''</table><p>В каждом прогоне проверены замена процесса, подтверждённый заголовок и фактическое чтение. Файлы отдельных прогонов находятся в каталогах <a href="windows/baseline/">baseline</a> и <a href="windows/durable/">durable</a>.</p>
<h2>Сборка исходников</h2><table><tr><th>Среда</th><th>Тестов</th><th>Падений</th><th>Ошибок</th><th>Пропущено</th></tr>'''
for title,folder in [('Linux + SQLite',accept/'linux'),('Windows + PostgreSQL',accept/'windows/suite')]:
    body+=row(title,*tests(folder))
body+='''</table><p>В числе проверок — повтор принятого перевода с чтением остатков, два конкурентных резерва одного товара, потеря запроса и потеря ответа, неполные наблюдения и повреждённые рецепты.</p>
<h2>Сравнение на одном известном дефекте</h2><table><tr><th>Порядок</th><th>Успешные серии</th><th>Всего опытов</th><th>Медиана времени серии</th></tr>'''
for k,t in [('random','Случайный'),('guided','С приоритетом чтения')]:
    s=metrics[k];body+=row(t,f"{s['found']} из {s['series']}",s['trials'],f"{s['median_all_series_seconds']:.2f} с")
body+='''</table><p>По 10 seed на режим. Лимит 6 опытов на серию. Результаты характеризуют единственную встроенную задачу.</p>
<h2>Приёмка версии 1.0</h2><p>Статус — не принята. Для банковского дефекта отсутствует требуемая серия до и после исправления. Есть открытые требования по общему поиску, переносу правил, аварийному восстановлению и ресурсным пределам.</p>
<p><a href="STATUS.md">Матрица AT01–AT14</a> · <a href="cli-results.json">Проверки CLI</a> · <a href="../benchmarks/document-comparison/summary.csv">Сырые измерения поиска</a></p></html>'''
(accept/'report.html').write_text(body,encoding='utf8')
