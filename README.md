# Rolling XP

Compare XP gained and XP per hour across ten moving windows, from 5 minutes to 7 days. The plugin runs alongside RuneLite's XP Tracker and keeps its own history.

![Hourly rates with simulated gains](docs/total.png) ![Expanded Strength graph with simulated gains](docs/curve.png)

## Using the sidebar

Open the gold stopwatch in the RuneLite sidebar. The initial view shows **Total** across all periods. Click a period to chart it and see which skills contributed. Pick a skill from the dropdown or click its row below the table to see that skill's history.

* **XP** shows cumulative gains from the start of the selected period. **XP/h** shows the rate in each interval. The number above the plot covers the entire selected period. Gaps in the bars indicate missing timer data.
* Click the plot to expand or shrink it. Hover to inspect an interval or focus the chart and use the arrow keys. Escape clears the reading.
* Each skill shows gains, rate, XP left and estimated training time to the next level. Progress continues through virtual levels after 99, with 200M XP as the final goal. Hover for exact figures. A paused skill keeps its recorded rate.
* Open **Timers** to change how XP/h is calculated. Hover over a period for the full figures and the time used for XP/h.

The last 5, 15 and 30 minutes, 1, 3, 6, 12 and 24 hours, and 3 and 7 days always follow real time. Gains expire individually as they leave each window. There is no midnight reset.

| Logged-in time only | Auto-pause | Time used for XP/h |
| --- | --- | --- |
| On | On (default) | Each skill starts on its first XP gain of the session. Its timer stops at logout or after the configured time without XP. The next gain restarts it. Total responds to XP in any skill. |
| On | Off | All recorded logged-in time within the window, including idle time. |
| Off | Inactive | The full length of the window, including time offline and time before tracking began. |

Auto-pause defaults to 5 minutes. The threshold is shared across skills and can be set from 1 to 60 minutes. Each skill has its own timer. Changing the threshold recalculates past rates from the recorded gains. XP gained stays the same in all modes. A dash means no time has elapsed for that rate. Very short samples can give volatile estimates.

## History

Only XP changes observed in this client count. Login, world hops and profile switches set a fresh baseline. XP earned on mobile or while the plugin was disabled cannot be assigned to a precise time and is excluded.

The plugin writes local files per RuneScape profile under `.runelite/rolling-xp/`. A save runs every minute and on logout, shutdown or disable. Each save retains seven days plus an hour so timers crossing the oldest window have the correct starting point. Inactive profiles are pruned on reuse. For a backup, close RuneLite and copy the folder. If a history file cannot be read, the plugin leaves it alone and tracks in memory until restarted. No external service is required.

## Running and testing

With a JDK installed (tested with Java 21), double-click **Start Rolling XP.cmd** on Windows or run `./gradlew run` from the repository. This opens a RuneLite development client with Rolling XP bundled for local testing. The regular client is unchanged.

Run `gradlew.bat clean check jar` on Windows or `./gradlew clean check jar` on other platforms. Tests render RuneLite sidebar previews with synthetic data under `build/screens/`. The JAR in `build/libs/` is a plugin artifact and requires a RuneLite host.

The original stopwatch artwork is in [docs/icon.svg](docs/icon.svg). The sidebar previews use RuneLite's look and feel and skill icons.
