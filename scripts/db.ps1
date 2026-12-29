param(
    [ValidateSet('patient', 'appointment')]
    [string]$Service = 'patient',
    [switch]$Help
)

$SERVICES = @{
    patient = @{
        Container = 'patient-db'
        UserKey   = 'POSTGRES_USER'
        DbKey     = 'POSTGRES_DB'
        User      = 'careconnect'
        Db        = 'patient_db'
    }
    appointment = @{
        Container = 'appointment-db'
        UserKey   = 'APPOINTMENT_POSTGRES_USER'
        DbKey     = 'APPOINTMENT_POSTGRES_DB'
        User      = 'careconnect'
        Db        = 'appointment_db'
    }
}

if ($Help) {
    Write-Host @'
scripts/db.ps1 - run psql inside a CareConnect database container.

Usage
  ./scripts/db.ps1                                   patient_db, interactive prompt
  ./scripts/db.ps1 -Service appointment              appointment_db, interactive prompt
  ./scripts/db.ps1 -c "\dt"                          run one command and exit
  ./scripts/db.ps1 -Service appointment -c "select * from appointments;"
  ./scripts/db.ps1 -Help                             this text

Services
  patient      container patient-db      database patient_db      (default)
  appointment  container appointment-db  database appointment_db

Start a database first
  docker compose up -d patient-db appointment-db

Inside the prompt
  \dt              list tables
  \d patients      one table's columns, indexes and constraints
  \x               toggle wide-row (key/value) output
  \?               list psql backslash commands
  \h SELECT        SQL syntax help
  \r               discard a half-typed statement
  \q               quit

  Backslash commands take no semicolon; SQL is not sent until you type ';'.
  A prompt ending in -# instead of =# means the statement is unfinished.
  One command per line: \dt and SELECT cannot share a line.

User and database names are read from the root .env, falling back to the .env.example values.
'@
    return
}

$svc = $SERVICES[$Service]
$user = $svc.User
$db = $svc.Db

$envFile = Join-Path $PSScriptRoot '..\.env'
if (Test-Path $envFile) {
    foreach ($line in Get-Content $envFile) {
        if ($line -match "^\s*$($svc.UserKey)\s*=\s*(.+?)\s*$") { $user = $Matches[1] }
        elseif ($line -match "^\s*$($svc.DbKey)\s*=\s*(.+?)\s*$") { $db = $Matches[1] }
    }
}

$running = docker ps --format '{{.Names}}'
if ($running -notcontains $svc.Container) {
    Write-Host "Container '$($svc.Container)' is not running (is Docker Desktop started?)." -ForegroundColor Yellow
    Write-Host "  docker compose up -d $($svc.Container)" -ForegroundColor Yellow
    exit 1
}

# -t needs a real terminal; drop it when input is piped or redirected (scripts, CI).
$tty = if ([Console]::IsInputRedirected) { '-i' } else { '-it' }

docker exec $tty $svc.Container psql -U $user -d $db @args
