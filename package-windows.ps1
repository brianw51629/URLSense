$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

$AppName = "URLSense"
$AppVersion = "1.0.0"
$Jar = "target\URLSense.jar"
$MainClass = "UrlSenseService"

function Fail($message) {
    Write-Host "package-windows.ps1: $message" -ForegroundColor Red
    exit 1
}

$candidates = @()
if ($env:JAVA_HOME) { $candidates += $env:JAVA_HOME }
$candidates += (Get-ChildItem "$env:USERPROFILE\.jdks" -Directory -ErrorAction SilentlyContinue |
    Sort-Object Name -Descending | ForEach-Object { $_.FullName })
foreach ($dir in $candidates) {
    if (Test-Path (Join-Path $dir "bin\jpackage.exe")) {
        $env:JAVA_HOME = $dir
        $env:PATH = (Join-Path $dir "bin") + ";" + $env:PATH
        break
    }
}
foreach ($tool in "java", "jpackage", "jdeps", "jar") {
    if (-not (Get-Command $tool -ErrorAction SilentlyContinue)) {
        Fail "'$tool' not found. Install a full JDK 21 or newer (a plain Java runtime has no jpackage)."
    }
}
$versionText = cmd /c "java -version 2>&1" | Out-String
if ($versionText -notmatch 'version "(\d+)') { Fail "Couldn't read the Java version." }
if ([int]$Matches[1] -lt 21) { Fail "Java 21 or newer is required (found $($Matches[1]))." }

if ($env:SKIP_MAVEN -ne "1") {
    if (-not (Get-Command mvn -ErrorAction SilentlyContinue)) {
        Fail "'mvn' not found. Install Maven, or build in IntelliJ (Maven tool window > Lifecycle > package) and run:  `$env:SKIP_MAVEN = '1'; .\package-windows.ps1"
    }
    & mvn -q -DskipTests clean package
    if ($LASTEXITCODE -ne 0) { Fail "The Maven build failed." }
}
if (-not (Test-Path $Jar)) { Fail "$Jar not found. Run 'mvn package' first." }

$entries = (& jar tf $Jar) -join "`n"
if ($entries -match '(?m)^config\.properties$') { Fail "$Jar contains a config.properties (it could hold real API keys). Remove it and rebuild." }
if ($entries -notmatch [regex]::Escape("$MainClass.class")) { Fail "$Jar doesn't contain $MainClass. Pull the latest code and rebuild." }

$modules = "java.desktop,java.net.http,java.logging,java.naming,jdk.httpserver,jdk.unsupported"
$available = (& java --list-modules) -join "`n"
foreach ($m in "jdk.crypto.ec", "jdk.crypto.cryptoki") {
    if ($available -match "(?m)^$([regex]::Escape($m))@") { $modules += ",$m" }
}
$deps = (& jdeps --multi-release 21 --ignore-missing-deps --print-module-deps $Jar 2>$null | Select-Object -Last 1)
if ($deps) { $modules += ",$deps" }
Write-Host "Bundling Java modules: $modules"

if (Test-Path dist) { Remove-Item dist -Recurse -Force }
New-Item -ItemType Directory dist\input, dist\bundle | Out-Null
Copy-Item $Jar dist\input\
& jpackage --type app-image --name $AppName --app-version $AppVersion `
    --input dist\input --main-jar URLSense.jar --main-class $MainClass `
    --java-options "-Djava.awt.headless=true" --add-modules $modules --dest dist\bundle
if ($LASTEXITCODE -ne 0) { Fail "jpackage failed." }
if (-not (Test-Path "dist\bundle\$AppName\$AppName.exe")) { Fail "jpackage didn't produce $AppName.exe." }

$iscc = (Get-Command ISCC -ErrorAction SilentlyContinue).Source
if (-not $iscc) {
    foreach ($path in "$env:LOCALAPPDATA\Programs\Inno Setup 6\ISCC.exe",
                      "${env:ProgramFiles(x86)}\Inno Setup 6\ISCC.exe",
                      "$env:ProgramFiles\Inno Setup 6\ISCC.exe") {
        if (Test-Path $path) { $iscc = $path; break }
    }
}
if (-not $iscc) { Fail "Inno Setup 6 not found. Install it with:  winget install JRSoftware.InnoSetup   (then open a new PowerShell window)." }
& $iscc "packaging\windows\installer.iss"
if ($LASTEXITCODE -ne 0) { Fail "Inno Setup failed." }

Write-Host ""
Write-Host "Done: dist\URLSense-Setup.exe"
Write-Host "Test it: double-click it. Windows may show 'Windows protected your PC': click More info, then Run anyway."
