; The Windows installer of NetworkHelm, built by Inno Setup 6.7 from the app image Compose makes. The task
; :app:desktopApp:packageInnoSetup passes the version, image, file list, startup checks and output folder. The wizard follows the light or dark
; mode of Windows.
;
; the wizard, /PORTABLE or a filename ending in -portable.exe can start NetworkHelm without installing it.
; the first start of a version unpacks it once into a folder of its own in the local application data,
; with only the progress shown, and every later start runs it from there at once. Nothing goes to the Start menu or the
; list of installed programs, and the data stays in the folder "NetworkHelm data" beside the file. The file is saved with
; a BOM, which Inno Setup needs for the Russian texts.
#ifndef AppVersion
  #error Build the installer with packageInnoSetup
#endif
; /DLegacy=1 makes the flavour for Windows 7 and 8, /DArm64=1 the one for Windows on ARM: another runtime, the same installer
#ifdef Legacy
  #define Flavor "-legacy"
#else
  #ifdef Arm64
    #define Flavor "-arm64"
  #else
    #define Flavor ""
  #endif
#endif

[Setup]
AppId={{6B2F6E1C-4C58-4E0A-9D35-2C7A3E1D8F41}
AppName=NetworkHelm
AppVersion={#AppVersionName}
AppVerName=NetworkHelm {#AppVersionName}
AppPublisher=vasmarfas
AppCopyright=Copyright vasmarfas
VersionInfoVersion={#AppVersion}
DefaultDirName={autopf}\NetworkHelm
DefaultGroupName=NetworkHelm
DisableProgramGroupPage=yes
; for the current user, as the MSI; /ALLUSERS installs for everyone with administrator rights
PrivilegesRequired=lowest
PrivilegesRequiredOverridesAllowed=commandline
#ifdef Arm64
ArchitecturesAllowed=arm64
ArchitecturesInstallIn64BitMode=arm64
#else
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
#endif
#ifdef Legacy
MinVersion=6.1sp1
#else
MinVersion=10.0
#endif
; the class data archives of the image hold the time of every jar and are skipped if one differs; rounded down to two
; seconds, as Inno Setup does by default, a jar written at an odd second would cost the start 0.6 s
TimeStampRounding=0
Uninstallable=not IsPortable
CreateUninstallRegKey=not IsPortable
LicenseFile=..\..\..\LICENSE
SetupIconFile=..\icons\networkhelm.ico
UninstallDisplayIcon={app}\NetworkHelm.exe
UninstallDisplayName=NetworkHelm
WizardStyle=modern dynamic windows11 includetitlebar hidebevels
; the first page shows the picture of the wizard, as the last one does
DisableWelcomePage=no
; the pictures are dark and serve both modes; without the DynamicDark ones the dark mode puts its own in their place
WizardImageFile=wizard-202.png,wizard-269.png,wizard-336.png,wizard-403.png,wizard-430.png,wizard-534.png
WizardImageFileDynamicDark=wizard-202.png,wizard-269.png,wizard-336.png,wizard-403.png,wizard-430.png,wizard-534.png
WizardSmallImageFile=small-58.png,small-72.png,small-87.png,small-101.png,small-116.png,small-145.png
WizardSmallImageFileDynamicDark=small-58.png,small-72.png,small-87.png,small-101.png,small-116.png,small-145.png
ShowLanguageDialog=auto
CloseApplications=yes
RestartApplications=no
Compression=lzma2/max
SolidCompression=yes
OutputDir={#OutputDir}
OutputBaseFilename=NetworkHelm-{#AppVersionName}{#Flavor}-setup

[Languages]
Name: "en"; MessagesFile: "compiler:Default.isl"
Name: "ru"; MessagesFile: "compiler:Languages\Russian.isl"

[Messages]
#ifdef Legacy
en.WindowsVersionNotSupported=This flavour of NetworkHelm needs Windows 7 with Service Pack 1 or newer (64-bit); this computer runs an older version of Windows.
ru.WindowsVersionNotSupported=Этой сборке NetworkHelm нужна Windows 7 с Service Pack 1 и новее (64-разрядная); на этом компьютере стоит более старая версия Windows.
#else
en.WindowsVersionNotSupported=NetworkHelm needs Windows 10 or newer (64-bit); this computer runs an older version of Windows. For 64-bit Windows 7 SP1 and 8 the release has a file marked legacy.
ru.WindowsVersionNotSupported=NetworkHelm работает на Windows 10 и новее (64-разрядной); на этом компьютере стоит более старая версия Windows. Для 64-разрядных Windows 7 SP1 и 8 в релизе есть файл с пометкой legacy.
#endif

[CustomMessages]
en.ModeTitle=How to start NetworkHelm
en.ModeDescription=Install it, or run it from this file without installing.
en.ModeText=Without installing, NetworkHelm unpacks itself once into a folder of its own in the local application data and starts from there at once afterwards. It is not added to the Start menu or to the installed programs; settings and saved routers stay in the folder "NetworkHelm data" beside this file.
en.ModeInstall=Install on this computer
en.ModePortable=Run without installing
en.Unpacking=Unpacking NetworkHelm
en.Occupied=Choose an empty folder or the folder of a previous NetworkHelm EXE installation. Keep MSI and portable copies separate.
en.StartFailed=Could not start NetworkHelm.
en.MarkerFailed=Could not save the version of the unpacked files.
en.UnpackingText=This happens once for this version; NetworkHelm starts as soon as it is unpacked.
ru.ModeTitle=Как запустить NetworkHelm
ru.ModeDescription=Установить или запустить из этого файла без установки.
ru.ModeText=Без установки NetworkHelm один раз распаковывается в свою папку в локальных данных приложений и дальше запускается из неё сразу. В меню «Пуск» и в списке установленных программ он не появляется; настройки и сохранённые роутеры остаются в папке «NetworkHelm data» рядом с этим файлом.
ru.ModeInstall=Установить на этот компьютер
ru.ModePortable=Запустить без установки
ru.Unpacking=Распаковка NetworkHelm
ru.Occupied=Выберите пустую папку или папку предыдущей установки NetworkHelm через EXE. Для MSI и переносной версии нужны отдельные папки.
ru.StartFailed=Не удалось запустить NetworkHelm.
ru.MarkerFailed=Не удалось сохранить версию распакованных файлов.
ru.UnpackingText=Это происходит один раз для этой версии; NetworkHelm запустится, как только распакуется.

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"; Flags: unchecked; Check: not IsPortable

[Files]
Source: "{#AppImage}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs
Source: "{#ImageFiles}"; DestDir: "{app}"; Flags: ignoreversion; Check: IsPortable

[Icons]
Name: "{group}\NetworkHelm"; Filename: "{app}\NetworkHelm.exe"; WorkingDir: "{app}"; Check: not IsPortable
Name: "{autodesktop}\NetworkHelm"; Filename: "{app}\NetworkHelm.exe"; WorkingDir: "{app}"; Tasks: desktopicon; Check: not IsPortable

[Run]
Filename: "{app}\NetworkHelm.exe"; WorkingDir: "{app}"; Description: "{cm:LaunchProgram,NetworkHelm}"; Flags: nowait postinstall skipifsilent; Check: not IsPortable

[Code]
const
  PortableSuffix = '-portable.exe';
var
  ModePage: TInputOptionWizardPage;
  Portable: Boolean;
  InstallDir: String;
  OldConfig: TArrayOfString;

function FileAttributes(Name: String): LongWord;
  external 'GetFileAttributesW@kernel32.dll stdcall';

function SetEnvironmentVariable(Name: String; Value: String): BOOL;
  external 'SetEnvironmentVariableW@kernel32.dll stdcall';

function IsPortable: Boolean;
begin
  Result := Portable;
end;

function PortableAsked: Boolean;
var
  Name: String;
  I: Integer;
begin
  Name := ExtractFileName(ExpandConstant('{srcexe}'));
  Result := (Length(Name) >= Length(PortableSuffix)) and
    (CompareText(Copy(Name, Length(Name) - Length(PortableSuffix) + 1, Length(PortableSuffix)), PortableSuffix) = 0);
  for I := 1 to ParamCount do
    if CompareText(ParamStr(I), '/PORTABLE') = 0 then
      Result := True;
end;

// the unpacked copy of this version, kept for the next start
function PortableDir: String;
begin
  Result := ExpandConstant('{localappdata}\NetworkHelm\portable\{#AppVersionName}{#Flavor}');
end;

// Without its app folder in PATH the launcher of Java 17 starts itself again, suspended, and moves the copy into a job object
// of its own; on Windows 7 a process started by Setup from Explorer is already in a job, and the copy stayed suspended
procedure AddAppToPath(Dir: String);
begin
  SetEnvironmentVariable('PATH', GetEnv('PATH') + ';' + Dir + '\app');
end;

function KnownImage(Dir: String): Boolean;
var
  Lines: TArrayOfString;
  I: Integer;
  Main, Desktop: Boolean;
begin
  Result := False;
  if not LoadStringsFromFile(Dir + 'app\NetworkHelm.cfg', Lines) then
    Exit;
  Main := False;
  Desktop := False;
  for I := 0 to GetArrayLength(Lines) - 1 do
  begin
    if Lines[I] = 'app.mainclass=com.vasmarfas.networkhelm.MainKt' then
      Main := True;
    if Pos('app.classpath=$APPDIR\desktopApp-', Lines[I]) = 1 then
      Desktop := True;
  end;
  Result := Main and Desktop;
end;

function SameJar(Path: String): Boolean;
var
  Digest, Suffix: String;
  I: Integer;
begin
  Result := False;
  if not FileExists(Path) or ((FileAttributes(Path) and $400) <> 0) then
    Exit;
  Digest := GetMD5OfFile(Path);
  if Length(Digest) <> 32 then
    Exit;
  Suffix := '-';
  for I := 0 to 15 do
  begin
    if Digest[2*I+1] <> '0' then
      Suffix := Suffix + Digest[2*I+1];
    Suffix := Suffix + Digest[2*I+2];
  end;
  Suffix := Suffix + '.jar';
  Result := CompareText(Copy(Path, Length(Path) - Length(Suffix) + 1, Length(Suffix)), Suffix) = 0;
end;

procedure RetireOldJars;
var
  Dir, Name, Prefix: String;
  Current: TArrayOfString;
  I, J: Integer;
  Used: Boolean;
begin
  Prefix := 'app.classpath=$APPDIR\';
  Dir := AddBackslash(ExpandConstant('{app}')) + 'app\';
  if (GetArrayLength(OldConfig) = 0) or ((FileAttributes(RemoveBackslash(Dir)) and $400) <> 0) then
    Exit;
  if not KnownImage(AddBackslash(ExpandConstant('{app}'))) then
    Exit;
  if not LoadStringsFromFile(Dir + 'NetworkHelm.cfg', Current) then
    Exit;
  for I := 0 to GetArrayLength(OldConfig) - 1 do
  begin
    if Pos(Prefix, OldConfig[I]) <> 1 then
      Continue;
    Name := Copy(OldConfig[I], Length(Prefix) + 1, Length(OldConfig[I]));
    if (Name <> ExtractFileName(Name)) or (Pos('/', Name) > 0) or (Pos(':', Name) > 0) or
       (CompareText(ExtractFileExt(Name), '.jar') <> 0) then
      Continue;
    Used := False;
    for J := 0 to GetArrayLength(Current) - 1 do
      if CompareText(OldConfig[I], Current[J]) = 0 then
      begin
        Used := True;
        Break;
      end;
    if not Used then
      try
        if SameJar(Dir + Name) then
          if not DeleteFile(Dir + Name) then
            Log('Could not remove old jar ' + Name);
      except
        Log(GetExceptionMessage);
      end;
  end;
end;

function ImageFile(Path: String; Expected: Int64): Boolean;
var
  Size: Int64;
begin
  Result := FileSize64(Path, Size) and (Size = Expected);
end;

function PortableReady: Boolean;
var
  Version: AnsiString;
  Dir: String;
begin
  Dir := PortableDir + '\';
  Result := False;
  if not LoadStringFromFile(Dir + '.unpacked', Version) or
     (Version <> '{#AppVersionName}') or not KnownImage(Dir) then
    Exit;
#include ImageChecks
  Result := True;
end;

function StartPortable: Boolean;
var
  Code: Integer;
begin
  SetEnvironmentVariable('NETWORKHELM_HOME', ExpandConstant('{src}\NetworkHelm data'));
  AddAppToPath(PortableDir);
  Result := Exec(PortableDir + '\NetworkHelm.exe', '', PortableDir, SW_SHOWNORMAL, ewNoWait, Code);
  if not Result then
    Log('Could not start NetworkHelm: ' + SysErrorMessage(Code));
end;

// A version unpacked before starts at once. Setup always shows its Ready page when no page came before it, so the
// first portable start runs itself again silently, with only the progress of unpacking shown; Setup may not start its
// own file, cmd may.
function InitializeSetup: Boolean;
var
  Code: Integer;
begin
  Result := True;
  if not PortableAsked then
    Exit;
  if PortableReady and StartPortable then
    Result := False
  else if not WizardSilent then
  begin
    Result := not Exec(ExpandConstant('{cmd}'), '/c start "" "' + ExpandConstant('{srcexe}') + '" /SILENT /SUPPRESSMSGBOXES /PORTABLE /LANG=' + ActiveLanguage, '', SW_HIDE, ewNoWait, Code);
    if Result then
      Log('Could not restart Setup: ' + SysErrorMessage(Code));
  end;
end;

procedure SetPortable(Enabled: Boolean);
begin
  if Portable = Enabled then
    Exit;
  if Enabled then
  begin
    InstallDir := WizardForm.DirEdit.Text;
    WizardForm.DirEdit.Text := PortableDir;
  end
  else
    WizardForm.DirEdit.Text := InstallDir;
  Portable := Enabled;
end;

procedure InitializeWizard;
begin
  ModePage := CreateInputOptionPage(wpWelcome, CustomMessage('ModeTitle'), CustomMessage('ModeDescription'), CustomMessage('ModeText'), True, False);
  ModePage.Add(CustomMessage('ModeInstall'));
  ModePage.Add(CustomMessage('ModePortable'));
  if PortableAsked then
    ModePage.SelectedValueIndex := 1
  else
    ModePage.SelectedValueIndex := 0;
  SetPortable(ModePage.SelectedValueIndex = 1);
end;

function NextButtonClick(CurPageID: Integer): Boolean;
begin
  if CurPageID = ModePage.ID then
    SetPortable(ModePage.SelectedValueIndex = 1);
  Result := True;
end;

// a portable start goes from the choice straight to unpacking and ends with NetworkHelm started
function ShouldSkipPage(PageID: Integer): Boolean;
begin
  Result := Portable and (PageID <> ModePage.ID);
end;

procedure CurPageChanged(CurPageID: Integer);
begin
  if Portable and (CurPageID = wpInstalling) then
  begin
    WizardForm.PageNameLabel.Caption := CustomMessage('Unpacking');
    WizardForm.PageDescriptionLabel.Caption := CustomMessage('UnpackingText');
  end;
end;

// Restart Manager cannot close the launcher: it has no window and waits for the copy of itself that runs NetworkHelm. The
// window of that copy is asked to close as by its cross, both processes end with it, and what still runs after 20 s, as a
// quit held by safe mode, is left to the dialog of Setup
function PrepareToInstall(var NeedsRestart: Boolean): String;
var
  Code: Integer;
  Dir: String;
begin
  Result := '';
  if Portable then
    Exit;
  Dir := AddBackslash(ExpandConstant('{app}'));
  if DirExists(Dir + 'NetworkHelm data') or FileExists(Dir + '.unpacked') or
     ((DirExists(Dir + 'app') or DirExists(Dir + 'runtime') or FileExists(Dir + 'NetworkHelm.exe')) and
      not (FileExists(Dir + 'unins000.exe') and FileExists(Dir + 'unins000.dat') and KnownImage(Dir))) then
  begin
    Result := CustomMessage('Occupied');
    Exit;
  end;
  if KnownImage(Dir) then
    LoadStringsFromFile(Dir + 'app\NetworkHelm.cfg', OldConfig);
  StringChangeEx(Dir, '''', '''''', True);
  Exec(ExpandConstant('{sys}\WindowsPowerShell\v1.0\powershell.exe'),
    '-NoProfile -NonInteractive -ExecutionPolicy Bypass -Command "$d = ''' + Dir + '''; ' +
    '$p = @(Get-Process NetworkHelm -ErrorAction SilentlyContinue | Where-Object { $_.Path -and $_.Path.StartsWith($d, [StringComparison]::OrdinalIgnoreCase) }); ' +
    'foreach ($i in $p) { [void]$i.CloseMainWindow() }; ' +
    'if ($p.Count -gt 0) { $p | Wait-Process -Timeout 20 -ErrorAction SilentlyContinue }"',
    '', SW_HIDE, ewWaitUntilTerminated, Code);
end;

procedure CurStepChanged(CurStep: TSetupStep);
begin
  if Portable and (CurStep = ssPostInstall) then
  begin
    if not SaveStringToFile(PortableDir + '\.unpacked', '{#AppVersionName}', False) then
      RaiseException(CustomMessage('MarkerFailed'));
    if not StartPortable then
      RaiseException(CustomMessage('StartFailed'));
  end;
  if not Portable and (CurStep = ssPostInstall) then
  begin
    RetireOldJars;
    AddAppToPath(ExpandConstant('{app}'));
  end;
end;
