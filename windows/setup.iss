[Setup]
AppId=vmessprotocol.Windows
AppName=vmessprotocol
AppVersion=1.0.0-beta.1
DefaultDirName={localappdata}\Programs\vmessprotocol
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
OutputDir=..\dist
OutputBaseFilename=vmessprotocol-windows-v1.0.0-beta.1-setup
SetupIconFile=app.ico
UninstallDisplayIcon={app}\vmessprotocol.exe
Compression=lzma2/fast
SolidCompression=yes
WizardStyle=modern
[Files]
Source: "..\package\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs
[Icons]
Name: "{autoprograms}\vmessprotocol"; Filename: "{app}\vmessprotocol.exe"
Name: "{autodesktop}\vmessprotocol"; Filename: "{app}\vmessprotocol.exe"
[Run]
Filename: "{app}\vmessprotocol.exe"; Description: "Launch vmessprotocol"; Flags: nowait postinstall skipifsilent
[Registry]
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Run"; ValueType: none; ValueName: "vmessprotocol"; Flags: dontcreatekey uninstallDeleteValue
