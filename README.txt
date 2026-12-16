STUDY ENVIRONMENT - WINDOWS DESKTOP APP
========================================

This is a private, offline study simulation. All teacher profiles, conversations,
assignment messages and notifications are fictional. It does not connect to a
school account or Microsoft Teams, and it sends nothing to real teachers.

WHAT IS INCLUDED
- Teams-inspired desktop workspace with Activity, Chat, Teams, Assignments,
  Calendar, Files and Settings.
- Editable fictional teacher names and subjects.
- Add/edit assignments and mark them turned in.
- Automatic reminders at configurable hours before deadlines.
- Simulated teacher follow-ups when deadlines pass.
- Windows desktop notifications.
- System-tray background mode.
- Optional launch at Windows sign-in.
- Local JSON persistence.

BUILD THE WINDOWS INSTALLER
1. Install Node.js LTS from https://nodejs.org/
2. Extract this ZIP to a normal folder (not inside the ZIP preview).
3. Open that folder in File Explorer.
4. Click the address bar, type cmd, and press Enter.
5. Run:
      npm install
      npm run dist
6. The installer will be created in the dist folder.

RUN WITHOUT BUILDING AN INSTALLER
After step 1-3, run:
      npm install
      npm start

IMPORTANT BACKGROUND BEHAVIOUR
- Closing the window hides the app in the Windows system tray.
- The app must remain running in the tray for deadline checks and notifications.
- Enable "Start with Windows" in Settings to have it launch after sign-in.
- Use the tray icon's "Quit completely" option to stop it. No app can deliver
  local scheduled notifications after it has been fully quit unless a separate
  Windows scheduled task/service is installed.
- Windows notification permissions must be enabled for the app.

DEADLINE LOGIC
- The app checks every 30 seconds and immediately at launch.
- Each configured reminder threshold is sent once per assignment.
- One overdue message is sent when the deadline passes, with another follow-up
  six hours later.
- Quiet hours suppress Windows pop-up notifications, but messages are still
  recorded in the app.
- Default assignment dates are sample dates. Edit them to match your actual plan.

DATA
The app stores data in Electron's userData directory. Use Settings > Open data
folder to inspect the local data location. Reset all local data is available in
Settings.
