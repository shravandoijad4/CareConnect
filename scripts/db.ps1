# Open psql inside the patient-db container, or run a single query.
#
#   ./scripts/db.ps1                              interactive prompt (\dt lists tables, \q quits)
#   ./scripts/db.ps1 -c "SELECT * FROM patients;"  run one query and exit
#
# User and database come from .env (POSTGRES_USER / POSTGRES_DB); falls back to the .env.example values.

$envFile = Join-Path $PSScriptRoot '..\.env'
$cfg = @{ POSTGRES_USER = 'careconnect'; POSTGRES_DB = 'patient_db' }
if (Test-Path $envFile) {
    foreach ($line in Get-Content $envFile) {
        if ($line -match '^\s*(POSTGRES_USER|POSTGRES_DB)\s*=\s*(.+?)\s*$') { $cfg[$Matches[1]] = $Matches[2] }
    }
}

# -t needs a real terminal; drop it when input is piped or redirected (scripts, CI).
$tty = if ([Console]::IsInputRedirected) { '-i' } else { '-it' }

docker exec $tty patient-db psql -U $cfg.POSTGRES_USER -d $cfg.POSTGRES_DB @args
