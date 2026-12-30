# Better XP Tracker

Compare XP gained and XP per hour across eleven moving windows from 5 minutes to 30 days, or choose All time. The plugin runs alongside RuneLite's XP Tracker and keeps its own history.

![Default overview](docs/simple.png) ![All rolling periods](docs/simple-periods.png)

The previews show simulated training in RuneLite's native look and feel.

## Using the sidebar

Open the gold stopwatch in the RuneLite sidebar. **Simple** shows Total and every skill that earned XP in the selected period. Scroll through a long list below the chart. Each skill shows its XP gain and its own hourly rate. The thin line beneath a skill shows its share of total XP. Hover for exact values or click a skill to open its chart.

**Active first** puts skills trained in the current session within the configured inactivity timeout at the top. Among active skills, XP earned in the last minute determines the order. Ties and inactive skills are ranked by XP in the selected period. The displayed numbers always cover the selected period. Inactive rows are dimmed.

In the Better XP Tracker settings, **Skill order** also offers **Most XP** and **Most recent**. Older archived drops are ordered at 15-minute precision. Pins stay at the top of Details. **Skills in Simple** defaults to **All** and can be limited to **3** or **5**.

Click **Last hour** to compare all twelve periods. Choose a row to update the graph and ranking. Click **Details** for the full tracker and **Simple** to return. Switching views keeps the selected period. RuneLite remembers the view you last chose.

**30 days** covers the most recent 30 days. **All time** covers all XP recorded by this plugin for this character, including past sessions. Its XP/h uses the selected timer mode starting when tracking began. Choose either period in the sidebar or the analysis window. All time has no previous period to compare.

### Reviewing a session offline

After logout, **Offline** shows the last recorded time. Hover for the date. XP, XP/h, active skill order and rolling windows stay at that instant. Browse periods, charts, analysis, records and history as usual. Reset, undo, pin and goal edits are disabled until tracking resumes. On login the windows catch up to real time, and the tracker establishes a fresh XP baseline.

After the first successful save with 1.2.4, reopening RuneLite displays the last tracked character on this device before login. This view is visible to anyone using the same local RuneLite installation. A small local file named `last-session` stores the profile key, timestamp and skill XP. Existing per-profile history files keep their format.

![Last recorded session](docs/offline.png)

### World changes

Tracking pauses on PvP Arena, beta, no-save, tournament and Quest Speedrunning worlds. The last tracked session stays visible. Ordinary PvP worlds count normally. Leagues and Deadman use RuneLite's separate character profiles.

The tracker waits for the world and profile to settle and for Hitpoints XP to load. During the first five updates after establishing a baseline, temporary zeros for previously trained skills are ignored. An increase of 10 million XP or more in one skill on a single update during this short window sets a new baseline for that skill. Other gains still count. This safeguard only affects new samples.

### Starting a fresh measurement

Right-click a skill in **Simple**, **Details** or the analysis window and choose **Reset** when you switch training methods. XP gained, XP/h and estimated actions for that skill start over across all eleven rolling periods. All time always includes the full history. Each period still rolls forward as usual. The reset is saved for this character. Total XP, the full XP distribution, other skills, goals, history and records stay intact.

Right-click the skill and choose **Undo reset** to show the full periods again, including XP earned since the reset. **Simple** offers an undo button for 15 seconds even if the skill disappears from the list. You can also find the skill in **Details** or the analysis window.

## Detailed view

![Rolling hourly rates](docs/total.png) ![Expanded Strength graph](docs/curve.png) ![Pinned Slayer skill](docs/skill.png)

Pick a skill from the dropdown to filter the table or click a skill row to open its details. Pin skills to keep them at the top of this view. The progress bars here show progress toward a level or goal.

* **XP** shows cumulative gains from the start of the selected period. **XP/h** shows the rate in each interval. The number above the plot covers the entire selected period. Gaps in the bars indicate missing timer data.
* Click the plot to expand or shrink it. Hover to inspect an interval or focus the chart and use the arrow keys. Escape clears the reading.
* **Split** shows how much each skill contributed. The trend column compares XP/h against the immediately preceding window of the same length. It needs enough history for both periods, at least one minute of counted time in each, and a positive previous rate.
* Each skill shows gains, rate and estimated training time. Open the row for XP left, active time and the best recorded five-minute gain extrapolated to XP/h. Progress continues through virtual levels after 99, with 200M XP as the final goal. A paused skill keeps its recorded rate while the relevant gains remain in the window.
* Action estimates appear when at least five XP-bearing ticks vary by at most one XP in the selected window. Multiple gains on one tick count as a single action. Mixed activities can skew the estimate.
* In **Goals**, choose the next level, 99, a custom level up to 126, 20M, 50M, 100M, 200M or any XP target. For a daily or weekly gain, enter your planned remaining training minutes to calculate the required XP/h. Update that time manually as your plans change. Goals reset at local midnight each day or on Monday for weekly goals. Pins and goals are specific to the character.
* Collapse sections using their headings. RuneLite's Better XP Tracker settings let you choose the starting period, remember the last skill, change the layout, toggle trends and progress bars, hide paused skills, change skill colors, enable animations and overlay the previous period.
* Open **Timers** to change how XP/h is calculated. Hover over a period for the full figures and the time used for XP/h.

## Analysis and personal records

![Strength and Hitpoints compared with the previous hour](docs/analysis.png)

**Analyze** opens a resizable window that can sit on another monitor. Check multiple skills to plot them on the same scale. In XP/h mode, dashed lines show averages and dots mark peaks. **Compare previous** adds dotted curves from the preceding window. Drag to measure a shorter interval, use the zoom buttons to adjust it, then click **Reset** to return to live updates. Switch to cumulative XP or the distribution view to see gains.

**Records** shows your best rolling 5 minutes, 30 minutes, hour, 24 hours and 7 days, plus your longest logged-in session. Choose Total or an individual skill and click a record to see the saved curve. **History** groups gains by local day, week, month, year or all time.

[Weekly goal](docs/goals.png) · [Personal records](docs/records.png) · [All-time history](docs/history.png)

## Timers

While tracking, the last 5, 15 and 30 minutes, 1, 3, 6, 12 and 24 hours, and 3, 7 and 30 days always follow real time. Gains expire individually as they leave each window. There is no midnight reset.

| Logged-in time only | Auto-pause | Time used for XP/h |
| --- | --- | --- |
| On | On (default) | Each skill starts on its first XP gain of the session. Its timer stops at logout or after the configured time without XP. The next gain restarts it. Total responds to XP in any skill. |
| On | Off | All recorded logged-in time within the window, including idle time. |
| Off | Inactive | The full length of the window, including time offline and time before tracking began. |

Auto-pause defaults to 5 minutes. The threshold is shared across skills and can be set from 1 to 60 minutes. Each skill has its own timer. Changing the threshold recalculates past rates from the recorded gains. XP gained stays the same in all modes. A dash means no time has elapsed for that rate. Very short samples can give volatile estimates.

## History

Only XP changes observed in this client count. Login, world hops and profile switches set a fresh baseline. XP earned on mobile or while the plugin was disabled cannot be assigned to a precise time and is excluded.

The plugin stores history locally per RuneScape profile in `.runelite/plugin-data/better-xp-tracker/` using RuneLite's Filepath API. A save runs every minute and on logout, shutdown or disable. On first access, RuneLite moves an existing `.runelite/rolling-xp/` folder to the new location if the destination does not already exist. If both folders exist, the new one takes precedence and the old one remains untouched. For a backup, close RuneLite and copy the history folder before upgrading.

Detailed gains are retained for 30 days plus one hour. Older charts use 15-minute XP summaries. The archive also keeps compact timing intervals so changing the auto-pause threshold recalculates long-term rates. If a previous version already discarded timing data, the affected logged-in rates show a dash. Real-time rates and the recorded XP are still available. Inactive profiles are pruned on reuse. If a history file cannot be read, the plugin leaves it alone and tracks in memory until restarted. No external service is required.

## Running and testing

With a JDK installed (tested with Java 21), double-click **Start Better XP Tracker.cmd** on Windows or run `./gradlew run` from the repository. This opens a RuneLite development client with Better XP Tracker bundled for local testing. The regular client is unchanged.

Run `gradlew.bat clean check jar` on Windows or `./gradlew clean check jar` on other platforms. Tests render RuneLite sidebar previews with synthetic data under `build/screens/`. The JAR in `build/libs/` is a plugin artifact and requires a RuneLite host.

The original stopwatch artwork is in [docs/icon.svg](docs/icon.svg). The sidebar previews use RuneLite's look and feel and skill icons.
