param(
    [Parameter(Mandatory=$true)][string]$Work,
    [Parameter(Mandatory=$true)][string]$PgBin
)
$ErrorActionPreference = 'Stop'
if (Test-Path $Work) {throw 'Measurement requires a new work directory'}
New-Item -ItemType Directory $Work | Out-Null
$workDir = (Resolve-Path $Work).Path
$jar = (Resolve-Path (Join-Path $PSScriptRoot '..\target\aether-0.2.0.jar')).Path
$java = Join-Path $env:JAVA_HOME 'bin\java.exe'
$listener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback,0)
$listener.Start()
$port = $listener.LocalEndpoint.Port
$listener.Stop()
$env:AETHER_PG_URL = "jdbc:postgresql://127.0.0.1:$port/postgres"
$env:AETHER_PG_USER = 'aether'
& "$PgBin\initdb.exe" -D "$workDir\data" -A trust -U aether -E UTF8 --no-locale *> "$workDir\init.log"
if($LASTEXITCODE -ne 0){throw 'initdb failed'}
& "$PgBin\pg_ctl.exe" -D "$workDir\data" -o "-h 127.0.0.1 -p $port" -l "$workDir\postgres.log" -w start
if($LASTEXITCODE -ne 0){throw 'PostgreSQL startup failed'}
try {
    & $java -jar $jar doctor
    if ($LASTEXITCODE -ne 0) {throw 'doctor failed'}
    & $java -jar $jar explore --strategy guided --seed 17 --budget 10m --out "$workDir\search"
    if ($LASTEXITCODE -ne 10) {throw 'expected a confirmed document violation'}
    & $java -jar $jar replay --case "$workDir\search\finding" --mode durable --out "$workDir\durable"
    if ($LASTEXITCODE -ne 0) {throw 'corrected document replay failed'}
} finally {
    & "$PgBin\pg_ctl.exe" -D "$workDir\data" -w stop
    if ($LASTEXITCODE -ne 0) {throw 'database shutdown failed'}
}
exit 0
