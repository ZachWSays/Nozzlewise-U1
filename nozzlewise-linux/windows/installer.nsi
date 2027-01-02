; The installer for Windows. Only for the person who runs it, so Windows asks for no password.
; The app starts an update itself by opening this file as nozzlewise-update.exe: then it asks nothing and opens the app again.
Unicode true
!ifndef QUICK ; for trying things out: four minutes less
  SetCompressor /SOLID lzma
!endif
RequestExecutionLevel user
Name "${NAME}"
OutFile "${OUT}"
InstallDir "$LOCALAPPDATA\Programs\${APP}"
BrandingText "${NAME} ${VERSION}"
VIProductVersion "${VERSION}.0"
VIAddVersionKey "ProductName" "${NAME}"
VIAddVersionKey "InternalName" "${APP}"
VIAddVersionKey "ProductVersion" "${VERSION}"
VIAddVersionKey "FileVersion" "${VERSION}"
VIAddVersionKey "FileDescription" "${NAME} Setup"
VIAddVersionKey "CompanyName" "Nozzlewise"
VIAddVersionKey "LegalCopyright" "AGPL-3.0"
!define KEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\${APP}"

!include MUI2.nsh
!include LogicLib.nsh
!include WinVer.nsh
!include x64.nsh
!define MUI_ICON "${ICON}"
!define MUI_UNICON "${ICON}"
!define MUI_ABORTWARNING
!define MUI_WELCOMEPAGE_TEXT "${WHAT}, from one window.$\r$\n$\r$\nThis installs ${NAME} ${VERSION} for you alone. If an older version is here, the new one takes its place, and your printers, presets and settings stay.$\r$\n$\r$\nClick Install to begin."
!define MUI_PAGE_CUSTOMFUNCTION_SHOW named
!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_INSTFILES
!define MUI_FINISHPAGE_RUN "$INSTDIR\${APP}.exe"
!define MUI_FINISHPAGE_RUN_TEXT "Open ${NAME}"
!define MUI_FINISHPAGE_SHOWREADME ""
!define MUI_FINISHPAGE_SHOWREADME_TEXT "Put an icon on the desktop"
!define MUI_FINISHPAGE_SHOWREADME_FUNCTION desktop
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "English"
Var again
Var tries

Function named
  GetDlgItem $0 $HWNDPARENT 1
  SendMessage $0 ${WM_SETTEXT} 0 "STR:Install"
FunctionEnd
Function desktop
  CreateShortcut "$DESKTOP\${NAME}.lnk" "$INSTDIR\${APP}.exe"
FunctionEnd

Function .onInit
  ${IfNot} ${RunningX64}
  ${OrIfNot} ${AtLeastWin10}
    MessageBox MB_ICONSTOP "${NAME} needs Windows 10 or 11, 64-bit." /SD IDOK
    Abort
  ${EndIf}
  ${If} $EXEFILE == "nozzlewise-update.exe"
    SetSilent silent
    StrCpy $again 1
  ${EndIf}
FunctionEnd

; The app, its tray icon and its connection end a little after one another, and a file in use can't be replaced. One that runs can't be opened for
; writing. Each answer goes into $busy, as looking at the error flag with ${Errors} also clears it: a second look always says that all is well.
Var busy
!macro FREE FILE
  ${If} ${FileExists} "$INSTDIR\${FILE}"
    ClearErrors
    FileOpen $0 "$INSTDIR\${FILE}" a
    ${If} ${Errors}
      StrCpy $busy 1
    ${Else}
      FileClose $0
    ${EndIf}
  ${EndIf}
!macroend
!macro GONE un
Function ${un}gone
  ${IfNot} ${FileExists} "$INSTDIR\${APP}.exe"
    Return
  ${EndIf}
  ${If} $again != 1
    ExecWait '"$INSTDIR\${APP}.exe" --quit'
  ${EndIf}
  StrCpy $tries 0
  ${Do}
    StrCpy $busy 0
    !insertmacro FREE "runtime\bin\server\jvm.dll"
    !insertmacro FREE "${APP}.exe"
    !insertmacro FREE "app\resources\nozzlewise-tray.exe"
    !insertmacro FREE "app\resources\nozzlewise-net.exe"
    ${If} $busy == 0
      Delete "$INSTDIR\${APP}.exe"
      Return
    ${EndIf}
    IntOp $tries $tries + 1
    ${If} $tries == 30 ; 15 seconds
      nsExec::Exec '"$SYSDIR\taskkill.exe" /F /T /IM ${APP}.exe'
    ${EndIf}
    Sleep 500
  ${LoopUntil} $tries > 50
  MessageBox MB_ICONEXCLAMATION "${NAME} is still open. Choose Quit in its window, or right-click its icon near the clock, and try again." /SD IDOK
  Abort
FunctionEnd
!macroend
!insertmacro GONE ""
!insertmacro GONE "un."

Section
  Call gone
  RMDir /r "$INSTDIR\app"
  RMDir /r "$INSTDIR\runtime"
  RMDir /r "$INSTDIR\licenses"
  SetOutPath "$INSTDIR"
  File /r "${ROOT}/*"
  WriteUninstaller "$INSTDIR\uninstall.exe"
  CreateShortcut "$SMPROGRAMS\${NAME}.lnk" "$INSTDIR\${APP}.exe"
  ; What notifications are shown as, and where a click on one goes.
  WriteRegStr HKCU "Software\Classes\AppUserModelId\${APP}" "DisplayName" "${NAME}"
  WriteRegStr HKCU "Software\Classes\AppUserModelId\${APP}" "IconUri" "$INSTDIR\app\resources\icon.png"
  WriteRegStr HKCU "Software\Classes\${APP}" "" "URL:${NAME}"
  WriteRegStr HKCU "Software\Classes\${APP}" "URL Protocol" ""
  WriteRegStr HKCU "Software\Classes\${APP}\shell\open\command" "" '"$INSTDIR\app\resources\nozzlewise-tray.exe" --hit "%1"'
  WriteRegStr HKCU "${KEY}" "DisplayName" "${NAME}"
  WriteRegStr HKCU "${KEY}" "DisplayVersion" "${VERSION}"
  WriteRegStr HKCU "${KEY}" "DisplayIcon" "$INSTDIR\${APP}.exe"
  WriteRegStr HKCU "${KEY}" "Publisher" "Nozzlewise"
  WriteRegStr HKCU "${KEY}" "URLInfoAbout" "${HOME}"
  WriteRegStr HKCU "${KEY}" "InstallLocation" "$INSTDIR"
  WriteRegStr HKCU "${KEY}" "UninstallString" '"$INSTDIR\uninstall.exe"'
  WriteRegStr HKCU "${KEY}" "QuietUninstallString" '"$INSTDIR\uninstall.exe" /S'
  WriteRegDWORD HKCU "${KEY}" "EstimatedSize" ${SIZE}
  WriteRegDWORD HKCU "${KEY}" "NoModify" 1
  WriteRegDWORD HKCU "${KEY}" "NoRepair" 1
  ${If} $again == 1
    Exec '"$INSTDIR\${APP}.exe"'
  ${EndIf}
SectionEnd

Section "Uninstall"
  Call un.gone
  RMDir /r "$INSTDIR\app"
  RMDir /r "$INSTDIR\runtime"
  RMDir /r "$INSTDIR\licenses"
  Delete "$INSTDIR\LICENSE.txt"
  Delete "$INSTDIR\uninstall.exe"
  RMDir "$INSTDIR"
  Delete "$SMPROGRAMS\${NAME}.lnk"
  Delete "$DESKTOP\${NAME}.lnk"
  DeleteRegKey HKCU "Software\Classes\AppUserModelId\${APP}"
  DeleteRegKey HKCU "Software\Classes\${APP}"
  DeleteRegKey HKCU "${KEY}"
  ; What can be fetched again goes. The rest only if the person says so.
  RMDir /r "$LOCALAPPDATA\${APP}\cache"
  MessageBox MB_YESNO|MB_DEFBUTTON2 "Also remove your printers, presets, downloads and settings in ${NAME}? Choose No if you may install it again." /SD IDNO IDNO +2
  RMDir /r "$LOCALAPPDATA\${APP}"
SectionEnd
