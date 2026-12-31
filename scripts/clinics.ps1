param(
    [switch]$Pending,
    [switch]$All,
    [string]$Approve,
    [string]$Disable,
    [switch]$Help
)

if ($Help) {
    Write-Host @'
scripts/clinics.ps1 - see which clinics are waiting for approval, and approve or suspend one.

Usage
  ./scripts/clinics.ps1                     clinics waiting for approval (the default)
  ./scripts/clinics.ps1 -Pending            the same, said out loud
  ./scripts/clinics.ps1 -All                every clinic, approved or not
  ./scripts/clinics.ps1 -Approve sunrise    let that clinic in: its staff can log in from now on
  ./scripts/clinics.ps1 -Disable sunrise    shut it off again, immediately
  ./scripts/clinics.ps1 -Help               this text

Why this is a script and not an endpoint
  Anyone may register a clinic (POST /api/clinics/register), and what that creates is DISABLED:
  the clinic row and its first ADMIN exist, the password is valid, and login is still refused.
  Approving is the moment a stranger becomes a tenant, so it is done by someone with the database
  owner's credentials, not by anything reachable from the internet.

What -Disable does
  Takes effect at once, not when the last token expires: AuthService refuses the login and
  JwtAuthFilter rejects tokens issued earlier. Appointments are NOT covered - appointment-service
  has no users table and keeps honouring an already-issued token until it expires (up to an hour).

Requires the root .env and a running patient-db container:
  docker compose up -d patient-db
'@
    return
}

$container = 'patient-db'
$user = 'careconnect'
$db = 'patient_db'

$envFile = Join-Path $PSScriptRoot '..\.env'
if (Test-Path $envFile) {
    foreach ($line in Get-Content $envFile) {
        if ($line -match '^\s*POSTGRES_USER\s*=\s*(.+?)\s*$') { $user = $Matches[1] }
        elseif ($line -match '^\s*POSTGRES_DB\s*=\s*(.+?)\s*$') { $db = $Matches[1] }
    }
}

$running = docker ps --format '{{.Names}}'
if ($running -notcontains $container) {
    Write-Host "Container '$container' is not running (is Docker Desktop started?)." -ForegroundColor Yellow
    Write-Host "  docker compose up -d $container" -ForegroundColor Yellow
    exit 1
}

function Invoke-ClinicSql([string]$sql) {
    docker exec -i $container psql -U $user -d $db -v ON_ERROR_STOP=1 -c $sql
}

# -t -A strips the header, the rule and the row count, so the caller gets the bare value.
# psql's table output is several lines, and PowerShell's -match on a string ARRAY filters it
# instead of returning a boolean, which silently makes every existence check true.
function Get-ClinicSqlValue([string]$sql) {
    ((docker exec -i $container psql -U $user -d $db -v ON_ERROR_STOP=1 -t -A -c $sql) -join '').Trim()
}

$slug = if ($Approve) { $Approve } elseif ($Disable) { $Disable } else { $null }
if ($slug) {
    $slug = $slug.Trim().ToLowerInvariant()
    # The slug is pasted straight into SQL below, so it is checked against the same shape the
    # application enforces before it goes anywhere near the database.
    if ($slug -notmatch '^[a-z0-9]+(-[a-z0-9]+)*$' -or $slug.Length -gt 63) {
        Write-Host "'$slug' is not a clinic address." -ForegroundColor Yellow
        exit 1
    }
}

if ($Approve) {
    $before = Get-ClinicSqlValue "select enabled from clinics where slug = '$slug';"
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    if (-not $before) {
        Write-Host "No clinic with address '$slug'." -ForegroundColor Yellow
        exit 1
    }
    if ($before -eq 't') {
        Write-Host "'$slug' is already approved." -ForegroundColor Yellow
        return
    }

    Write-Host "Approving '$slug'..." -ForegroundColor Cyan
    Invoke-ClinicSql @"
update clinics set enabled = true where slug = '$slug';
select id, slug, name, enabled from clinics where slug = '$slug';
"@
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    Write-Host "'$slug' is approved. Its admin can log in now." -ForegroundColor Green
    return
}

if ($Disable) {
    $before = Get-ClinicSqlValue "select enabled from clinics where slug = '$slug';"
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    if (-not $before) {
        Write-Host "No clinic with address '$slug'." -ForegroundColor Yellow
        exit 1
    }

    Write-Host "Disabling '$slug'..." -ForegroundColor Cyan
    Invoke-ClinicSql @"
update clinics set enabled = false where slug = '$slug';
select id, slug, name, enabled from clinics where slug = '$slug';
"@
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    Write-Host "'$slug' is off. Its staff are locked out immediately, tokens included." -ForegroundColor Green
    return
}

$where = if ($All) { '' } else { 'where not c.enabled' }
if (-not $All) {
    Write-Host 'Clinics waiting for approval (use -All to see every clinic):' -ForegroundColor Cyan
}

Invoke-ClinicSql @"
select c.id,
       c.slug,
       c.name,
       c.enabled,
       c.created_at,
       (select u.email from users u where u.clinic_id = c.id and u.role = 'ADMIN'
         order by u.id limit 1) as first_admin,
       (select count(*) from users u where u.clinic_id = c.id) as users
  from clinics c
  $where
 order by c.created_at desc, c.id desc;
"@
