; The installer of the program (Inno Setup 6). For one person, without the permission of an administrator.
;   ISCC /DVersion=1.0.0 /DBuilt=FOLDER_OF_THE_EXE /O FOLDER installer.iss
#ifndef Version
  #define Version "1.0.0"
#endif
#define Name "F25 צורב"

[Setup]
AppId={{6D0C5B1E-7C35-4F0B-9B1D-F25F1A5E0001}
AppName={#Name}
AppVersion={#Version}
AppVerName={#Name} {#Version}
VersionInfoVersion={#Version}
VersionInfoDescription={#Name}
DefaultDirName={localappdata}\Programs\F25Flasher
PrivilegesRequired=lowest
DisableDirPage=yes
DisableProgramGroupPage=yes
DisableReadyPage=yes
DisableWelcomePage=no
ShowLanguageDialog=no
MinVersion=10.0.17763
WizardStyle=modern
SetupIconFile=data\icon.ico
UninstallDisplayIcon={app}\F25Flasher.exe
UninstallDisplayName={#Name}
OutputBaseFilename=F25-Setup
Compression=lzma2/max
SolidCompression=yes
CloseApplications=force
RestartApplications=no

[Languages]
Name: "he"; MessagesFile: "compiler:Languages\Hebrew.isl"

[Messages]
he.WelcomeLabel1=התקנת {#Name}
he.WelcomeLabel2=התוכנה מעבירה טלפונים Qin F25 ו־Qin F21 Pro לאנדרואיד 17, צעד אחר צעד ובעברית.%n%nצריך כ־8 GB פנויים בכונן, וחיבור לאינטרנט להורדה הראשונה.
he.FinishedLabel=התוכנה מותקנת. אפשר לפתוח אותה מהסמל שעל שולחן העבודה.

[Files]
Source: "{#Built}\F25Flasher.exe"; DestDir: "{app}"; Flags: ignoreversion

[Icons]
Name: "{userprograms}\{#Name}"; Filename: "{app}\F25Flasher.exe"
Name: "{userdesktop}\{#Name}"; Filename: "{app}\F25Flasher.exe"

[Run]
Filename: "{app}\F25Flasher.exe"; Description: "פתיחת התוכנה"; Flags: nowait postinstall skipifsilent
; the program updated itself: it opens again
Filename: "{app}\F25Flasher.exe"; Flags: nowait; Check: Again

[UninstallDelete]
; the version that was downloaded, Google's tools and the logs
Type: filesandordirs; Name: "{localappdata}\F25Flasher"

[Code]
function Again: Boolean;
begin
  Result := WizardSilent and (ExpandConstant('{param:again|0}') = '1');
end;

procedure InitializeWizard;
begin
  WizardForm.NextButton.Default := True;
end;
