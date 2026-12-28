; One installer for every Windows PC: it holds the app for Intel and AMD (x64) and for
; Qualcomm Snapdragon (ARM64), and puts the right one in place.
; ISCC /DVersion=1.0.9 /DX64=folder /DArm64=folder /O<out> bbm-tube.iss
[Setup]
AppId={{6A8C5D0E-1E0B-4B8F-9E6C-BB7B1006F1A4}
AppName=1-play
AppVersion={#Version}
AppVerName=1-play {#Version}
AppPublisher=xskysharma
AppPublisherURL=https://github.com/xskysharma/1-play
AppSupportURL=https://github.com/xskysharma/1-play/issues
VersionInfoVersion={#Version}
DefaultDirName={autopf}\BBM-Tube
DefaultGroupName=1-play
DisableProgramGroupPage=yes
DisableDirPage=auto
; No administrator needed: it installs for the person who runs it.
PrivilegesRequired=lowest
PrivilegesRequiredOverridesAllowed=dialog
MinVersion=10.0.17763
ArchitecturesAllowed=x64compatible or arm64
ArchitecturesInstallIn64BitMode=x64compatible or arm64
Uninstallable=not IsPortableUpdate
CreateUninstallRegKey=not IsPortableUpdate
UninstallDisplayIcon={app}\1-play.exe
UninstallDisplayName=1-play
SetupIconFile=..\..\assets\bbm-tube.ico
WizardStyle=modern
WizardSmallImageFile=small.bmp
Compression=lzma2/ultra64
SolidCompression=yes
; the copy that finishes an update has no window that could be asked to close
CloseApplications=force
RestartApplications=yes
OutputBaseFilename=BBM-Tube-Setup-{#Version}
LicenseFile=..\..\LICENSE

[Tasks]
Name: desktopicon; Description: "Put 1-play on the desktop"; Check: not IsPortableUpdate

[Files]
Source: "{#Arm64}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs; Check: IsArm64
Source: "{#X64}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs solidbreak; Check: not IsArm64

[InstallDelete]
Type: files; Name: "{app}\bbm-tube.exe"
; an installed copy is not a portable one
Type: files; Name: "{app}\bbm-tube.portable"; Check: not IsPortableUpdate

[Icons]
Name: "{autoprograms}\1-play"; Filename: "{app}\1-play.exe"; AppUserModelID: OnePlay.Desktop; Check: not IsPortableUpdate
Name: "{autodesktop}\1-play"; Filename: "{app}\1-play.exe"; AppUserModelID: OnePlay.Desktop; Tasks: desktopicon

[Registry]
Root: HKA; Subkey: "Software\Classes\bbm-tube"; ValueType: string; ValueData: "URL:1-play"; Flags: uninsdeletekey; Check: not IsPortableUpdate
Root: HKA; Subkey: "Software\Classes\bbm-tube"; ValueType: string; ValueName: "URL Protocol"; ValueData: ""; Check: not IsPortableUpdate
Root: HKA; Subkey: "Software\Classes\bbm-tube\DefaultIcon"; ValueType: string; ValueData: "{app}\1-play.exe,0"; Check: not IsPortableUpdate
Root: HKA; Subkey: "Software\Classes\bbm-tube\shell\open\command"; ValueType: string; ValueData: """{app}\1-play.exe"" ""%1"""; Check: not IsPortableUpdate
; the app writes this one itself, for its notifications
Root: HKA; Subkey: "Software\Classes\AppUserModelId\OnePlay.Desktop"; ValueType: string; ValueName: "DisplayName"; ValueData: "1-play"; Flags: uninsdeletekey; Check: not IsPortableUpdate

[Run]
Filename: "{app}\1-play.exe"; Description: "Open 1-play"; Flags: nowait postinstall skipifsilent
; an update from inside the app opens it again
Filename: "{app}\1-play.exe"; Flags: nowait; Check: ReopenAfterUpdate

[Code]
function IsPortableUpdate: Boolean;
begin
  Result := ExpandConstant('{param:PORTABLEUPDATE|0}') = '1';
end;

function ReopenAfterUpdate: Boolean;
begin
  Result := WizardSilent and (ExpandConstant('{param:NOREOPEN|0}') <> '1');
end;
