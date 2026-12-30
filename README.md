# Quiet pomodoro
A pomodoro timer for Android that vibrates and never makes a sound. Each switch between focus and break is set in the phone's own alarm clock, so it buzzes with the screen off or the app closed.

`app/src/main/assets/index.html` is the screen. `Alarms.java` sets the alarms and does the vibrating. GitHub builds the app and tests it on virtual phones (`ci/test.py`); results land in `out/`.
