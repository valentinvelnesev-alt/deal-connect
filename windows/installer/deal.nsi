; Установщик Deal Connect. Собирается на Mac: scripts/build.sh
Unicode true
SetCompressor /SOLID lzma
RequestExecutionLevel admin
ManifestDPIAware true
!include MUI2.nsh
!include x64.nsh
!include WinVer.nsh
!include LogicLib.nsh
!include FileFunc.nsh

Name "Deal Connect"
OutFile "${OUT}"
InstallDir "$PROGRAMFILES64\Deal Connect"
VIProductVersion "${VERSION}.0"
VIAddVersionKey ProductName "Deal Connect"
VIAddVersionKey CompanyName "Deal VPN"
VIAddVersionKey FileDescription "Deal Connect"
VIAddVersionKey FileVersion "${VERSION}"
VIAddVersionKey LegalCopyright "Deal VPN"
!define KEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\DealConnect"
!define MUI_ICON "${ROOT}/assets/icon.ico"
!define MUI_UNICON "${ROOT}/assets/icon.ico"
!define MUI_FINISHPAGE_RUN
!define MUI_FINISHPAGE_RUN_FUNCTION Launch
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "Russian"
!insertmacro MUI_LANGUAGE "English"
LangString Old ${LANG_RUSSIAN} "Нужна 64-битная Windows 10 (1809 или новее) либо Windows 11."
LangString Old ${LANG_ENGLISH} "Windows 10 (1809 or newer) or Windows 11, 64-bit, is required."
LangString Arm ${LANG_RUSSIAN} "Для компьютеров с процессором ARM пока нет версии."
LangString Arm ${LANG_ENGLISH} "ARM computers are not supported yet."
LangString Bad ${LANG_RUSSIAN} "Служба Deal Connect не запустилась. Перезагрузите компьютер и установите ещё раз."
LangString Bad ${LANG_ENGLISH} "The Deal Connect service did not start. Restart the computer and install again."

; Окно открываем с обычными правами, а не с правами установщика.
Function Launch
  Exec '"$WINDIR\explorer.exe" "$INSTDIR\DealConnect.exe"'
FunctionEnd

Function .onInit
  ${If} ${IsNativeARM64}
    MessageBox MB_ICONSTOP "$(Arm)" /SD IDOK
    Abort
  ${EndIf}
  ${IfNot} ${RunningX64}
  ${OrIfNot} ${AtLeastWin10}
  ${OrIfNot} ${AtLeastBuild} 17763
    MessageBox MB_ICONSTOP "$(Old)" /SD IDOK
    Abort
  ${EndIf}
  SetRegView 64
FunctionEnd

; Останавливает службу и ждёт, пока она вернёт сеть и отпустит файлы.
!macro StopAll UN
Function ${UN}StopAll
  nsExec::ExecToLog '"$SYSDIR\taskkill.exe" /F /IM DealConnect.exe'
  Pop $0
  nsExec::ExecToLog '"$SYSDIR\sc.exe" stop DealConnect'
  Pop $0
  ${If} $0 == 0
    StrCpy $1 0
    ${Do}
      Sleep 500
      IntOp $1 $1 + 1
      nsExec::ExecToStack '"$SYSDIR\cmd.exe" /c sc query DealConnect | find "STOPPED"'
      Pop $0
      Pop $2
      ${If} $1 > 40
        ${ExitDo}
      ${EndIf}
    ${LoopUntil} $0 == 0
  ${EndIf}
FunctionEnd
!macroend
!insertmacro StopAll ""
!insertmacro StopAll "un."

Section
  SetShellVarContext all
  Call StopAll
  RMDir /r "$INSTDIR\core"
  RMDir /r "$INSTDIR\geo"
  SetOutPath "$INSTDIR"
  File /r "${APP}/*"
  WriteUninstaller "$INSTDIR\uninstall.exe"
  CreateShortCut "$SMPROGRAMS\Deal Connect.lnk" "$INSTDIR\DealConnect.exe"
  CreateShortCut "$DESKTOP\Deal Connect.lnk" "$INSTDIR\DealConnect.exe"
  ; Ссылки dealconnect:// из бота и кабинета открывают приложение.
  WriteRegStr HKLM "Software\Classes\dealconnect" "" "URL:Deal Connect"
  WriteRegStr HKLM "Software\Classes\dealconnect" "URL Protocol" ""
  WriteRegStr HKLM "Software\Classes\dealconnect\DefaultIcon" "" "$INSTDIR\DealConnect.exe"
  WriteRegStr HKLM "Software\Classes\dealconnect\shell\open\command" "" '"$INSTDIR\DealConnect.exe" "%1"'
  WriteRegStr HKLM "${KEY}" DisplayName "Deal Connect"
  WriteRegStr HKLM "${KEY}" DisplayVersion "${VERSION}"
  WriteRegStr HKLM "${KEY}" Publisher "Deal VPN"
  WriteRegStr HKLM "${KEY}" DisplayIcon "$INSTDIR\DealConnect.exe"
  WriteRegStr HKLM "${KEY}" UninstallString '"$INSTDIR\uninstall.exe"'
  WriteRegDWORD HKLM "${KEY}" NoModify 1
  WriteRegDWORD HKLM "${KEY}" NoRepair 1

  nsExec::ExecToStack '"$SYSDIR\sc.exe" query DealConnect'
  Pop $0
  Pop $1
  ${If} $0 != 0
    nsExec::ExecToLog '"$SYSDIR\sc.exe" create DealConnect binPath= "\"$INSTDIR\DealConnectService.exe\"" start= auto DisplayName= "Deal Connect"'
    Pop $0
  ${EndIf}
  nsExec::ExecToLog '"$SYSDIR\sc.exe" description DealConnect "Включает VPN для приложения Deal Connect."'
  Pop $0
  nsExec::ExecToLog '"$SYSDIR\sc.exe" failure DealConnect reset= 86400 actions= restart/3000/restart/10000//0'
  Pop $0
  nsExec::ExecToLog '"$SYSDIR\sc.exe" start DealConnect'
  Pop $0
  ${If} $0 != 0
    MessageBox MB_ICONEXCLAMATION "$(Bad)" /SD IDOK
  ${EndIf}
  ; Обновление идёт без окон: приложение само его начало и должно само вернуться.
  ${GetParameters} $0
  ClearErrors
  ${GetOptions} $0 "/UPDATE" $1
  ${IfNot} ${Errors}
    Call Launch
  ${EndIf}
SectionEnd

Section Uninstall
  SetRegView 64
  SetShellVarContext all
  Call un.StopAll
  nsExec::ExecToLog '"$SYSDIR\sc.exe" delete DealConnect'
  Pop $0
  Delete "$SMPROGRAMS\Deal Connect.lnk"
  Delete "$DESKTOP\Deal Connect.lnk"
  SetOutPath "$TEMP"
  RMDir /r "$INSTDIR"
  SetShellVarContext current
  RMDir /r "$LOCALAPPDATA\DealConnect"
  DeleteRegValue HKCU "Software\Microsoft\Windows\CurrentVersion\Run" "DealConnect"
  DeleteRegKey HKLM "Software\Classes\dealconnect"
  DeleteRegKey HKLM "${KEY}"
SectionEnd
