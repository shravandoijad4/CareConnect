param(
    [string]$Slug,
    [string]$Name,
    [string]$AdminEmail,
    [string]$AdminName = 'Administrator',
    [ValidateSet('docker', 'host')]
    [string]$Mode = 'docker',
    [switch]$Help
)

if ($Help -or -not $Slug -or -not $Name -or -not $AdminEmail) {
    Write-Host @'
scripts/new-clinic.ps1 - onboard a clinic by hand: create the clinic and its first ADMIN.

The clinic is created DISABLED, exactly like one that signs itself up through
POST /api/clinics/register. Approve it afterwards with ./scripts/clinics.ps1 -Approve <slug>.

Usage
  ./scripts/new-clinic.ps1 -Slug sunrise -Name "Sunrise Clinic" -AdminEmail admin@sunrise.example
  ./scripts/new-clinic.ps1 -Slug sunrise -Name "Sunrise Clinic" -AdminEmail admin@sunrise.example -AdminName "Dr Rao"
  ./scripts/new-clinic.ps1 ... -Mode host          run against a database on localhost instead
  ./scripts/new-clinic.ps1 -Help                   this text

Parameters
  -Slug         lowercase letters, digits and single inner hyphens, 3 to 63 characters. It
                becomes part of a hostname later (sunrise -> sunrise.yourproduct.com), it must
                be unused, and a reserved name such as www or api is refused.
  -Name         the clinic's display name, in quotes if it contains spaces.
  -AdminEmail   the first admin's login. Email is the login name and is unique across EVERY
                clinic, so an address already used anywhere is refused.
  -AdminName    shown in the UI. Defaults to Administrator.
  -Mode         docker (default) runs a one-off patient-service container on the compose
                network - the same image production runs.
                host runs ./mvnw spring-boot:run against POSTGRES_HOST (default localhost).

The password is never a parameter. The script prompts for it, keeps it in an environment
variable for the one run and clears it afterwards, so it stays out of PowerShell history and
out of the process command line that Task Manager and ps show. It is BCrypt-hashed by the
application before it reaches the database and is never printed back.
An automated caller that has already set APP_PROVISION_ADMIN_PASSWORD (from a secrets manager,
say) is not prompted. Do not set it by hand in a terminal: that is the history this avoids.

What it does
  Creates one row in clinics and one ADMIN in users, in ONE transaction. A duplicate slug or a
  duplicate email fails and writes nothing. It connects as the database OWNER (the credentials
  Flyway uses), because the application role may only read clinics and row-level security would
  refuse a user insert into a clinic the session is not in.

  It is the same ClinicProvisioningService that POST /api/clinics/register calls, so an
  operator-created clinic and a self-registered one are the same thing and go through the same
  approval. This path exists for the clinic that signs up over the phone, and for a deployment
  where the web entry point is not reachable. See docs/multi-tenancy-plan.md, Stage 6.

  The run starts no HTTP server and registers nothing in Eureka, so it can never be routed a
  real request. It does run Flyway, so onboarding cannot land on a schema older than the jar.

After it succeeds
  Nobody can log in yet. Approve the clinic:
    ./scripts/clinics.ps1 -Pending              see what is waiting
    ./scripts/clinics.ps1 -Approve <slug>       let it in
  Then the admin logs in through the gateway (POST http://localhost:8080/api/auth/login) and
  creates their own doctors and patients. Everything from there is normal application flow.

Requires the root .env (POSTGRES_PASSWORD, POSTGRES_APP_PASSWORD, JWT_SECRET) and, in docker
mode, the patient-db container:
  docker compose up -d patient-db
'@
    if (-not $Help) { exit 1 }
    return
}

$slugValue = $Slug.Trim().ToLowerInvariant()
if ($slugValue -notmatch '^[a-z0-9]+(-[a-z0-9]+)*$' -or $slugValue.Length -lt 3 -or $slugValue.Length -gt 63) {
    Write-Host "Slug '$Slug' is not usable." -ForegroundColor Yellow
    Write-Host 'It becomes part of a hostname, so use lowercase letters, digits and single inner' -ForegroundColor Yellow
    Write-Host "hyphens only, for example 'sunrise-clinic'." -ForegroundColor Yellow
    exit 1
}

$envFile = Join-Path $PSScriptRoot '..\.env'
if (-not (Test-Path $envFile)) {
    Write-Host "No .env found at $envFile." -ForegroundColor Yellow
    Write-Host '  Copy .env.example to .env and fill it in.' -ForegroundColor Yellow
    exit 1
}

if ($Mode -eq 'docker') {
    $running = docker ps --format '{{.Names}}'
    if ($running -notcontains 'patient-db') {
        Write-Host "Container 'patient-db' is not running (is Docker Desktop started?)." -ForegroundColor Yellow
        Write-Host '  docker compose up -d patient-db' -ForegroundColor Yellow
        exit 1
    }
}

# Already set by an automated caller (CI, a deployment job) - use it and do not prompt. Set
# interactively, it would be in this shell's history, which is why the script does not ask for it
# that way in the first place.
$plain = $env:APP_PROVISION_ADMIN_PASSWORD
$confirm = $plain
if (-not $plain) {
    $secure = Read-Host "Password for $AdminEmail (at least 8 characters, not shown)" -AsSecureString
    $plain = [Runtime.InteropServices.Marshal]::PtrToStringBSTR(
        [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure))
    $confirmSecure = Read-Host 'Repeat the password' -AsSecureString
    $confirm = [Runtime.InteropServices.Marshal]::PtrToStringBSTR(
        [Runtime.InteropServices.Marshal]::SecureStringToBSTR($confirmSecure))
}
if ($plain.Length -lt 8) {
    Write-Host 'The password must be at least 8 characters. Nothing was created.' -ForegroundColor Yellow
    exit 1
}
if ($plain -ne $confirm) {
    Write-Host 'The two passwords do not match. Nothing was created.' -ForegroundColor Yellow
    exit 1
}

# Everything travels as environment variables, never as arguments: Spring's relaxed binding maps
# APP_PROVISION_CLINIC_SLUG to app.provision.clinic.slug, and a command line is world-readable.
$env:SPRING_PROFILES_ACTIVE = 'provision'
$env:APP_PROVISION_CLINIC_SLUG = $slugValue
$env:APP_PROVISION_CLINIC_NAME = $Name
$env:APP_PROVISION_ADMIN_EMAIL = $AdminEmail
$env:APP_PROVISION_ADMIN_NAME = $AdminName
$env:APP_PROVISION_ADMIN_PASSWORD = $plain

Write-Host "Onboarding clinic '$slugValue' ($Name) in $Mode mode..." -ForegroundColor Cyan

try {
    if ($Mode -eq 'docker') {
        # --no-deps: do not start eureka-server and the rest for a run that talks only to the
        # database. -e NAME with no value passes the variable through from this shell, so the
        # password never appears in the docker command line either.
        docker compose --project-directory (Join-Path $PSScriptRoot '..') run --rm --no-deps `
            -e SPRING_PROFILES_ACTIVE `
            -e APP_PROVISION_CLINIC_SLUG `
            -e APP_PROVISION_CLINIC_NAME `
            -e APP_PROVISION_ADMIN_EMAIL `
            -e APP_PROVISION_ADMIN_NAME `
            -e APP_PROVISION_ADMIN_PASSWORD `
            patient-service
        $code = $LASTEXITCODE
    }
    else {
        Push-Location (Join-Path $PSScriptRoot '..\patient-service')
        try {
            & ./mvnw -q spring-boot:run
            $code = $LASTEXITCODE
        }
        finally {
            Pop-Location
        }
    }
}
finally {
    foreach ($name in 'SPRING_PROFILES_ACTIVE', 'APP_PROVISION_CLINIC_SLUG', 'APP_PROVISION_CLINIC_NAME',
        'APP_PROVISION_ADMIN_EMAIL', 'APP_PROVISION_ADMIN_NAME', 'APP_PROVISION_ADMIN_PASSWORD') {
        Remove-Item "env:$name" -ErrorAction SilentlyContinue
    }
    $plain = $null
    $confirm = $null
    [GC]::Collect()
}

if ($code -ne 0) {
    Write-Host ''
    Write-Host 'Onboarding failed. Nothing was created - the clinic and its admin are one transaction.' -ForegroundColor Red
    exit $code
}

Write-Host ''
Write-Host "Clinic '$slugValue' is created and DISABLED." -ForegroundColor Green
Write-Host "  Nobody can log in until it is approved:" -ForegroundColor Green
Write-Host "    ./scripts/clinics.ps1 -Approve $slugValue" -ForegroundColor Green
