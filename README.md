# Weighpoint

A weight tracker for Android, in the same family as [Habitlock](https://github.com/CantarinoG/habitlock) and [braindump](https://github.com/CantarinoG/braindump).

- Record your weight every day by sliding a ruler.
- See it on a graph you can pinch to zoom, with a line for every week and a colour for how much you were eating.
- Set a goal weight and the calories you eat a day, and see where that leads.
- Save today's weight with one tap from the home screen widget, which also shows the graph and statistics.
- Works offline and syncs when it can, with the same account as Habitlock and braindump.

## Build

Only Docker is needed:

```bash
./build.sh                          # tests and a debug APK in app/build/outputs/apk/debug
./build.sh :app:testDebugUnitTest   # any Gradle task
```

The tests draw every screen and widget size to `app/build/screens` and `app/build/widgets`.

## Layout

- `core/` works out averages, weekly changes and forecasts, and talks to the server. Plain Kotlin, no Android.
- `app/` is the Android app: storage, reminders, screens and the widget. The app and the widget share `ui/Charts.kt`.
- `supabase/migrations/` holds the tables. They live in their own `weighpoint` schema, which has to be listed under the exposed schemas of the Data API. Everyone can only read and write their own rows.
- `mockup/` has clickable mockups of the app and the widget with sample data: open them in a browser.

Forecasts are estimates: 7,700 kcal per kilogram, and what you burn is worked out from your last four weeks.
