; Inno Setup script: turns the built app and the extension into one installer, dist\URLSense-Setup.exe
; Built by package-windows.ps1. It installs for the current user only, so it never asks for admin rights.

#define AppName "URLSense"
#define AppVersion "1.0.0"

[Setup]
AppId={{CD25007A-A7B2-49B8-A1D5-69E35B66DE76}
AppName={#AppName}
AppVersion={#AppVersion}
AppPublisher=URLSense senior project
DefaultDirName={localappdata}\Programs\URLSense
DisableProgramGroupPage=yes
DisableDirPage=yes
PrivilegesRequired=lowest
ArchitecturesInstallIn64BitMode=x64compatible
OutputDir=..\..\dist
OutputBaseFilename=URLSense-Setup
Compression=lzma2
SolidCompression=yes
WizardStyle=modern
InfoAfterFile=after-install.txt
UninstallDisplayName=URLSense
CloseApplications=no

[Files]
Source: "..\..\dist\bundle\URLSense\*"; DestDir: "{app}\app"; Flags: recursesubdirs createallsubdirs ignoreversion
Source: "..\..\browser-extension\*"; DestDir: "{app}\Chrome Extension"; Excludes: "INSTALL.txt"; Flags: recursesubdirs createallsubdirs ignoreversion

[Registry]
; Start the background app every time this user logs in.
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Run"; ValueType: string; ValueName: "URLSense"; ValueData: """{app}\app\URLSense.exe"""; Flags: uninsdeletevalue

[Run]
; Start the app now, then show what to do next: Chrome's extensions page and the extension folder.
Filename: "{app}\app\URLSense.exe"; Flags: nowait runhidden
Filename: "{cmd}"; Parameters: "/c start """" chrome ""chrome://extensions"""; Flags: runhidden nowait skipifsilent
Filename: "{win}\explorer.exe"; Parameters: """{app}\Chrome Extension"""; Flags: nowait skipifsilent

[UninstallRun]
Filename: "{sys}\taskkill.exe"; Parameters: "/F /IM URLSense.exe"; Flags: runhidden; RunOnceId: "StopURLSense"

[Code]
function PrepareToInstall(var NeedsRestart: Boolean): String;
var
  ResultCode: Integer;
begin
  // Stop an older copy first, so its files can be replaced.
  Exec(ExpandConstant('{sys}\taskkill.exe'), '/F /IM URLSense.exe', '', SW_HIDE, ewWaitUntilTerminated, ResultCode);
  Result := '';
end;

procedure CurUninstallStepChanged(CurUninstallStep: TUninstallStep);
begin
  if CurUninstallStep = usPostUninstall then
  begin
    if MsgBox('Also delete your saved API keys (the .urlsense folder in your user folder)?',
              mbConfirmation, MB_YESNO or MB_DEFBUTTON2) = IDYES then
      DelTree(ExpandConstant('{%USERPROFILE}\.urlsense'), True, True, True);
  end;
end;
