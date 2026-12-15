; Renzo Hub launcher — a real .exe that starts the bundled JRE against the
; app jar and exits. NSIS compiles this tiny stub cross-platform, which is
; what lets the whole Windows artifact be produced from the Linux build host.
Unicode true
OutFile "${OUTDIR}\RenzoHub.exe"
Icon "${ICON}"
SilentInstall silent
AutoCloseWindow true
ShowInstDetails nevershow
RequestExecutionLevel user

Section
  SetOutPath "$EXEDIR"
  ; An in-app update left the next jar beside this one (DesktopUpdater). The
  ; app that wrote it is exiting, so its jar may stay locked for a moment:
  ; retry for ~20s, then start the current jar rather than nothing.
  IfFileExists "$EXEDIR\RenzoHub.jar.new" 0 launch
  StrCpy $0 0
  retry:
    Delete "$EXEDIR\RenzoHub.jar"
    IfFileExists "$EXEDIR\RenzoHub.jar" 0 swap
    IntOp $0 $0 + 1
    IntCmp $0 40 launch 0 launch
    Sleep 500
    Goto retry
  swap:
    Rename "$EXEDIR\RenzoHub.jar.new" "$EXEDIR\RenzoHub.jar"
  launch:
  ; allowAmbiguousCommands=false: strict argv quoting when the Hub launches
  ; an external player with server-supplied titles/URLs.
  ; jre\bin\RenzoHub.exe is javaw.exe with Renzo Hub's name and icon
  ; (brand-javaw.mjs), so that is what Task Manager shows.
  Exec '"$EXEDIR\jre\bin\RenzoHub.exe" -Djdk.lang.Process.allowAmbiguousCommands=false -jar "$EXEDIR\RenzoHub.jar"'
SectionEnd
