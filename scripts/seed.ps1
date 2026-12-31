param(
    [int]$Patients = 500,
    [int]$Appointments = 300,
    [string]$ClinicSlug = 'default',
    [switch]$Clean,
    [switch]$Help
)

$SEED_DOMAIN = 'seed.careconnect.local'

if ($Help) {
    Write-Host @'
scripts/seed.ps1 - fill both CareConnect databases with realistic dummy data.

Usage
  ./scripts/seed.ps1                     500 patients and 300 appointments
  ./scripts/seed.ps1 -Patients 5000      more patients
  ./scripts/seed.ps1 -Appointments 0     patients only
  ./scripts/seed.ps1 -ClinicSlug sunrise seed a clinic other than the default one
  ./scripts/seed.ps1 -Clean              delete every seeded row of every clinic
  ./scripts/seed.ps1 -Help               this text

Seeded patients all have an email ending @seed.careconnect.local, which is how
-Clean finds them again. Rows created through the app are never touched.

Rows are stamped with the clinic you name. Patients are spread across THAT
clinic's doctor profiles, and one in five is left unassigned; a clinic with no
doctors of its own gets patients that are all unassigned. Appointments go into appointment_db with the patient
and doctor name copied in, the same snapshot the booking API writes.

Requires both containers running:
  docker compose up -d patient-db appointment-db
'@
    return
}

$cfg = @{
    POSTGRES_USER             = 'careconnect'
    POSTGRES_DB               = 'patient_db'
    APPOINTMENT_POSTGRES_USER = 'careconnect'
    APPOINTMENT_POSTGRES_DB   = 'appointment_db'
}
$envFile = Join-Path $PSScriptRoot '..\.env'
if (Test-Path $envFile) {
    foreach ($line in Get-Content $envFile) {
        if ($line -match '^\s*(POSTGRES_USER|POSTGRES_DB|APPOINTMENT_POSTGRES_USER|APPOINTMENT_POSTGRES_DB)\s*=\s*(.+?)\s*$') {
            $cfg[$Matches[1]] = $Matches[2]
        }
    }
}

$running = docker ps --format '{{.Names}}'
foreach ($container in @('patient-db', 'appointment-db')) {
    if ($running -notcontains $container) {
        Write-Host "Container '$container' is not running (is Docker Desktop started?)." -ForegroundColor Yellow
        Write-Host '  docker compose up -d patient-db appointment-db' -ForegroundColor Yellow
        exit 1
    }
}

function Invoke-PatientDb {
    param([string]$Sql, [string[]]$Extra = @())
    $Sql | docker exec -i patient-db psql -U $cfg.POSTGRES_USER -d $cfg.POSTGRES_DB -v ON_ERROR_STOP=1 -q @Extra
}

function Invoke-AppointmentDb {
    param([string]$Sql, [string[]]$Extra = @())
    $Sql | docker exec -i appointment-db psql -U $cfg.APPOINTMENT_POSTGRES_USER -d $cfg.APPOINTMENT_POSTGRES_DB -v ON_ERROR_STOP=1 -q @Extra
}

function Read-Scalar {
    param([scriptblock]$Query)
    (& $Query) -join '' | ForEach-Object { $_.Trim() }
}

if ($Clean) {
    Write-Host 'Removing seeded rows...' -ForegroundColor Cyan
    $ids = Read-Scalar { Invoke-PatientDb "SELECT coalesce(string_agg(id::text, ','), '') FROM patients WHERE email LIKE '%@$SEED_DOMAIN';" @('-t', '-A') }
    if ($ids) {
        Invoke-AppointmentDb "DELETE FROM appointments WHERE patient_id IN ($ids);"
    }
    Invoke-PatientDb "DELETE FROM audit_logs WHERE entity_type = 'PATIENT' AND entity_id IN (SELECT id FROM patients WHERE email LIKE '%@$SEED_DOMAIN');"
    Invoke-PatientDb "DELETE FROM patients WHERE email LIKE '%@$SEED_DOMAIN';"
    Write-Host 'Seeded rows removed.' -ForegroundColor Green
    exit 0
}

$clinicId = Read-Scalar { Invoke-PatientDb "SELECT id FROM clinics WHERE slug = '$ClinicSlug';" @('-t', '-A') }
if (-not $clinicId) {
    Write-Host "No clinic with address '$ClinicSlug'." -ForegroundColor Yellow
    Write-Host '  ./scripts/clinics.ps1 -All' -ForegroundColor Yellow
    exit 1
}

$doctorCount = [int](Read-Scalar { Invoke-PatientDb "SELECT count(*) FROM doctor_profiles WHERE clinic_id = $clinicId;" @('-t', '-A') })
if ($doctorCount -eq 0) {
    Write-Host "Clinic '$ClinicSlug' has no doctor profiles, so every seeded patient will be unassigned." -ForegroundColor Yellow
}

$runId = (Get-Date).ToString('yyMMddHHmmss')

Write-Host "Seeding $Patients patients into clinic '$ClinicSlug' (id $clinicId) across $doctorCount doctor profiles..." -ForegroundColor Cyan

$patientSql = @"
WITH names AS (
    SELECT ARRAY['Aarav','Vivaan','Aditya','Vihaan','Arjun','Sai','Reyansh','Krishna','Ishaan','Rohan',
                 'Ananya','Diya','Aadhya','Saanvi','Myra','Anika','Kiara','Pari','Riya','Meera',
                 'Rahul','Nikhil','Pranav','Kabir','Dev','Aisha','Tara','Nisha','Priya','Sneha'] AS fns,
           ARRAY['Sharma','Verma','Patel','Reddy','Nair','Iyer','Mehta','Rao','Desai','Kulkarni',
                 'Joshi','Gupta','Singh','Chopra','Malhotra','Bose','Ghosh','Pillai','Shetty','Bhat'] AS lns
),
docs AS (
    SELECT id, (row_number() OVER (ORDER BY id)) - 1 AS rn FROM doctor_profiles WHERE clinic_id = $clinicId
)
INSERT INTO patients (first_name, last_name, email, phone, date_of_birth, gender, blood_group, created_at, doctor_id, clinic_id)
SELECT
    n.fns[1 + (g % array_length(n.fns, 1))],
    n.lns[1 + ((g / 7) % array_length(n.lns, 1))],
    'seed' || g || '-$runId.' || lower(n.lns[1 + ((g / 7) % array_length(n.lns, 1))]) || '@$SEED_DOMAIN',
    '9' || lpad(((g * 7919) % 1000000000)::text, 9, '0'),
    DATE '1945-01-01' + ((g * 9973) % 27000),
    (ARRAY['MALE','FEMALE','OTHER'])[1 + (g % 3)],
    (ARRAY['A+','A-','B+','B-','AB+','AB-','O+','O-'])[1 + (g % 8)],
    CURRENT_TIMESTAMP - ((g % 500) || ' days')::interval,
    CASE WHEN g % 5 = 0 OR $doctorCount = 0 THEN NULL ELSE (SELECT id FROM docs WHERE rn = g % GREATEST($doctorCount, 1)) END,
    $clinicId
FROM generate_series(1, $Patients) AS g, names n;
"@

Invoke-PatientDb $patientSql
if ($LASTEXITCODE -ne 0) {
    Write-Host 'Seeding patients failed; nothing further was written.' -ForegroundColor Yellow
    exit 1
}
$patientTotal = Read-Scalar { Invoke-PatientDb 'SELECT count(*) FROM patients;' @('-t', '-A') }
Write-Host "Patients now: $patientTotal" -ForegroundColor Green

if ($Appointments -le 0) { return }

Write-Host "Seeding $Appointments appointments..." -ForegroundColor Cyan

$pickSql = @"
SELECT p.id, p.first_name || ' ' || p.last_name, p.doctor_id, u.full_name
FROM patients p
JOIN doctor_profiles d ON d.id = p.doctor_id
JOIN users u ON u.id = d.user_id
WHERE p.email LIKE '%-$runId.%@$SEED_DOMAIN' AND p.clinic_id = $clinicId
ORDER BY p.id
LIMIT $Appointments;
"@

$rows = Invoke-PatientDb $pickSql @('-t', '-A', '-F', '|')

$statuses = @('SCHEDULED', 'COMPLETED', 'RESCHEDULED', 'CANCELLED')
$values = New-Object System.Collections.Generic.List[string]
$i = 0
foreach ($row in $rows) {
    if (-not $row) { continue }
    $parts = $row.Split('|')
    if ($parts.Count -lt 4) { continue }
    $patientName = $parts[1].Replace("'", "''")
    $doctorName = $parts[3].Replace("'", "''")
    $status = $statuses[$i % $statuses.Count]
    if ($status -eq 'SCHEDULED') { $offsetDays = ($i % 30) + 1 } else { $offsetDays = -1 * (($i % 90) + 1) }
    $when = (Get-Date).Date.AddDays($offsetDays).AddHours(9 + ($i % 8)).AddMinutes(($i % 4) * 15)
    $stamp = $when.ToString('yyyy-MM-dd HH:mm:ss')
    $values.Add("($($parts[0]), $($parts[2]), '$patientName', '$doctorName', TIMESTAMP '$stamp', '$status', $clinicId)")
    $i++
}

if ($values.Count -gt 0) {
    $insert = 'INSERT INTO appointments (patient_id, doctor_id, patient_name, doctor_name, appointment_date_time, status, clinic_id) VALUES ' +
              ($values -join ', ') + ';'
    Invoke-AppointmentDb $insert
}

$appointmentTotal = Read-Scalar { Invoke-AppointmentDb 'SELECT count(*) FROM appointments;' @('-t', '-A') }
Write-Host "Appointments now: $appointmentTotal" -ForegroundColor Green
