param(
    [string]$EnvFile = "$PSScriptRoot\..\.env",
    [string]$Mvn = "C:\Users\Utkarsh\Downloads\apache-maven-3.9.16-bin (1)\apache-maven-3.9.16\bin\mvn.cmd",
    [string]$JavaHome = $env:JAVA_HOME
)
if ([string]::IsNullOrWhiteSpace($JavaHome)) { throw "Set JAVA_HOME to a JDK 25 installation or pass -JavaHome." }
$java = Join-Path $JavaHome "bin\java.exe"
if (-not (Test-Path -LiteralPath $java)) { throw "JDK not found at '$JavaHome'." }
$javaVersion = & $java -version 2>&1 | Select-Object -First 1
if ($javaVersion -notmatch 'version "25(?:\.|")') { throw "JDK 25 is required; found: $javaVersion" }

# Reads db_url (postgresql://user:pass@host/db?params) from .env and starts the app.
$line = Get-Content $EnvFile | Where-Object { $_ -match '^\s*db_url\s*=' } | Select-Object -First 1
$url = ($line -split '=', 2)[1].Trim().Trim('"').Trim("'")
if ($url -notmatch '^postgres(ql)?://([^:]+):([^@]+)@([^/]+)/([^?]+)') { throw "db_url not in expected format" }
$env:DB_USER = [uri]::UnescapeDataString($Matches[2])
$env:DB_PASSWORD = [uri]::UnescapeDataString($Matches[3])
$env:DB_URL = "jdbc:postgresql://$($Matches[4])/$($Matches[5])?sslmode=require"
# Optional: SESSION_TTL_MINUTES=<n> in .env sets the idle timeout of login tokens (default 30).
$ttl = Get-Content $EnvFile | Where-Object { $_ -match '^\s*SESSION_TTL_MINUTES\s*=' } | Select-Object -First 1
if ($ttl) { $env:SESSION_TTL_MINUTES = ($ttl -split '=', 2)[1].Trim().Trim('"').Trim("'") }
$env:JAVA_HOME = $JavaHome
Set-Location $PSScriptRoot
& $Mvn -B spring-boot:run
