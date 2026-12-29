# The app's looks

The whole app draws in any of four looks. Pick one under **Surveys > Look** (in Big buttons and
Night: **Surveys > More > Look**); it changes at once and is remembered. The surveys, sketches,
exports and prints are the same in every look: only the screen changes.

| Look | For | Set-out |
|---|---|---|
| Classic | the look the app has had | one screen at a time, small buttons along the top |
| **Big buttons** | wet gloves, mud, moving about | the things done at every station are large named buttons at the bottom edge (the right edge sideways), the last shot is read back in large numbers |
| **Side by side** | a desk, daylight, a laptop or a large tablet | dark ink on paper white; list, plot and sketch next to each other, as many as the window has room for |
| **Night** | the dark, with eyes used to it | the plot fills the screen and the rest floats over it, in red and amber only |

`./gradlew :app:assembleDebug -Plook=big` (or `side`, `night`) builds an APK that opens in that
look until another is picked. Code: `Looks.kt` (every colour and size), `BigScreens.kt`,
`SideScreens.kt`, `MapScreen.kt`; all other screens are shared and read their sizes from the look.

## What was wrong with the screens before

Found by drawing every screen at eight window sizes and measuring them:

- The shot list's buttons were 40 dp (6.4 mm) with a 48 dp (7.6 mm) tap area, under the 9 to 10 mm
  the studies below ask for, and stood along the top edge, the hardest place to reach.
- What is used at every station (add, plot, sketch) looked the same as what is used once a trip
  (export, details), and none of it had a name on it.
- The last shot, the one to read back to the person at the instrument, was one 15 sp row of many.
- On anything wider than a tablet the screens only stretched: one list across 1920 dp.
- Long station names broke over two lines and pushed the shot count off the row.
- On a small phone the Save button of the longer forms was below the screen's edge.
- A mouse wheel, a right button and a keyboard did nothing.

All but the first three were faults in any look, so they are fixed in Classic too.

## What the research says, and what was done with it

| Finding | Source | Used for |
|---|---|---|
| For one-handed thumb taps, 9.2 mm targets for a single tap and 9.6 mm for several in a row are as good as larger ones; the middle of the screen is easiest and the corners hardest | [Parhi, Karlson and Bederson 2006](https://www.microsoft.com/en-us/research/?p=155150) | Big buttons: main buttons 72 dp (11.4 mm) high and over 90 dp wide, form buttons and rows 56 to 64 dp (9 to 10 mm) |
| Walking raises errors from 0.23 to 0.30 a tap; targets 20 to 40% larger make up for nearly all of it. Larger text does not help reading while walking | [Schildbach and Rukzio 2010](https://www.uni-ulm.de/fileadmin/website_uni_ulm/iui.inst.100/institut/Papers/Prof_Rukzio/2010/SchildbachMobileHCI2010.pdf) | Big buttons: the targets grew by a third to a half, body text by only 12% |
| An interface with few, large (11.4 mm) buttons was fastest, had the fewest errors and was liked best, standing and walking | [Kane, Wobbrock and Smith 2008](https://faculty.washington.edu/wobbrock/pubs/mobilehci-08.pdf) | Four buttons at the bottom, the rest behind More |
| For seated people speed and errors stop improving at 20 mm keys; the gap between them hardly matters | [Chen et al. 2013](https://pmc.ncbi.nlm.nih.gov/articles/PMC3572909) | Room went into the buttons, not the gaps (8 to 10 dp) |
| About 1 cm, with 2 mm between | [Nielsen Norman Group](https://www.nngroup.com/articles/touch-target-size/), [W3C's summary](https://www.w3.org/WAI/GL/mobile-a11y-tf/wiki/Summary_of_Research_on_Touch/Pointer_Target_Size) | The same |
| Firefighters' gloves made little difference once targets were large; words and digits were found faster than pictures | [Glove study, HCI International 2007](https://core.ac.uk/works/37181028) (abstract) | Every main button has its name under its picture |
| Reading at a glance: dark letters on light need 85 ms, light on dark 119 ms; letters 4 mm high 114 ms, 3 mm 166 ms | [Dobres et al. 2016](https://pmc.ncbi.nlm.nih.gov/articles/PMC5213401) | Side by side is dark on light; the last shot is in 30 to 44 sp numbers |
| Light mode reads better with normal sight, more so in small text | [Nielsen Norman Group](https://www.nngroup.com/articles/dark-mode/) | Side by side, whose text is the smallest, is light; it goes dark when Android is set to dark |
| In the dark, light on dark is read faster and red dazzles least | [Rempel et al.](https://web.uvic.ca/~agrempel/night_display.pdf) (5 people), [Mantiuk et al. 2009](https://www.cl.cam.ac.uk/~rkm38/pdfs/mantiuk09dcnliv.pdf) | Night: red and amber on black |
| Red's advantage for eyes used to the dark is small, and red light takes colour coding away | [Report AD0779407](https://apps.dtic.mil/sti/pdfs/AD0779407.pdf) | In Night, what colour says elsewhere is said in words, by a filled or hollow dot, or by brightness; and it is not the look to pick for everything |
| Lists beside their details from 840 dp wide, a rail in place of a bar from 600 dp | [Android's window sizes](https://developer.android.com/develop/adaptive-apps/guides/use-window-size-classes) and [layouts](https://developer.android.com/develop/adaptive-apps/guides/canonical-layouts) | Side by side: a rail from 600 dp, two panes from 840, three from 1400 |

Two cautions. The button studies were done with bare fingers on phones, mostly on level ground;
the one with gloves could be read only as an abstract. And none of this has been tried in a cave
yet: that is the test that counts.

## Measured on the app's own screens

Phone is 411 x 891 dp, tablet 960 x 600 dp, laptop 1920 x 1080 dp.

| | Classic | Big buttons | Side by side | Night |
|---|---|---|---|---|
| Add button, mm | 6.4 x 6.4 | **14.8 x 11.4** | 6.0 x 6.0 | 14.3 x 9.2 |
| Sketch tools, mm | 6.4 | **8.9** | 6.0 | 7.6 |
| Shots in view: phone, tablet, laptop | 24, 18, 34 | 12, 11, 22 | 23, 16, 32 | 8, 7, 21 |
| Room to draw: phone, tablet, laptop | 85%, 85%, 91% | 68%, 79%, 88% | 85%, 78%, 45% beside the list and profile | 72%, 82%, 90% |
| Words against the page (21 is black on white) | 15.6 | **21.0** | 17.1 | 8.4 |
| Light given off, against an all-white screen | 1.4 to 2.6% | 1.1 to 3.6% | 89 to 92% | **0.5 to 1.4%** |
| Blue light, against an all-white screen | 1.7 to 2.8% | 1.1 to 3.2% | 85 to 88% | **0.05 to 0.2%** |

So Big buttons costs half the rows of the shot list and, on a phone, a sixth of the drawing.

## Any window

Every look fits itself to the window it is given, also while the window changes: a phone either
way up, a tablet, half a split screen, a laptop's window. Specifically:

- Panes, rails, bars and the sizes of the large numbers go by the window's width, never by the
  kind of device. A changed window keeps the screen, the sketch and its undo.
- The shot table gives each column the room its longest entry needs, and makes the entries
  smaller together when that is still too much. Large figures and titles shrink rather than break.
- A form scrolls while its buttons stay in sight, also with the keyboard open.
- The mouse wheel zooms the plot and the sketch at the pointer; dragging with the right or middle
  button moves the page. On a computer the window isn't locked upright.
- Keys: 1 shots, 2 plot, 3 sketch, 4 stats, N add a shot, + and - zoom, 0 fit, Ctrl+Z undo, Ctrl+Y
  redo; in the sketch D draw, E erase, S select, M move. Next and Done on the keyboard fill in and
  save a typed shot. Android lists them with Search+/ .

The tests that keep it so:

- `LookFitTest`: every screen of every look in eight windows from 360 x 640 to 1920 x 1080 dp, with long
  names, with text at 1.6 times, and every form, also with the keyboard up. Nothing may be off the
  edge, cut off, broken inside a word, overlapping or too small to tap.
- `LookUseTest`: each look used by tapping and by the keyboard alone: every screen reached and left, a
  shot typed in, a window resized in the middle of a sketch.
- `LookColourTest`: the contrast of every pair of colours; no blue in Night; ink on paper.
- `ShortcutTest`: the keys.
