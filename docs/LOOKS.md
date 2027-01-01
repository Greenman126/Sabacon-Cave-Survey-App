# The app's looks

The whole app draws in any of five looks. It opens in **Side by side**, rebuilt on 1 Jan 2027 to take
over from Radial (29 Dec 2026), whose ring of buttons was not liked. Another is
under **Look** on the Surveys screen: on the round button's ring in Radial, behind **More** in Big buttons
and Night. It changes at once and is remembered. The surveys, sketches,
exports and prints are the same in every look: only the screen changes.

| Look | For | Set-out |
|---|---|---|
| **Side by side** | everything: a phone or tablet upright, and two panes sideways | every button in sight; upright one pane with the places to go along the bottom; sideways the shot list beside the plot, the sketch or the figures; dark ink on paper white, or light on dark when Android is set to dark |
| **Radial** | sketching, small screens, anyone who wants the toolbars gone | the list or the drawing fills the window; one or two small round buttons open a ring of eight |
| Classic | the look the app had first | one screen at a time, small buttons along the top |
| **Big buttons** | wet gloves, mud, moving about | the things done at every station are large named buttons at the bottom edge (the right edge sideways), the last shot is read back in large numbers |
| **Night** | the dark, with eyes used to it | the plot fills the screen and the rest floats over it, in red and amber only |

Side by side opens once even on a device where another look was picked in an earlier build; what is
picked after that stays (`CaveSurveyApp.look`, `StartLookTest`). Code: `Looks.kt` (every colour and size), `BigScreens.kt`,
`SideScreens.kt`, `MapScreen.kt`, `RadialScreens.kt` with `Ring.kt` and `RingShape.kt`; all other screens are shared and read their sizes from the look.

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
| Lists beside their details from 840 dp wide, a rail in place of a bar from 600 dp | [Android's window sizes](https://developer.android.com/develop/adaptive-apps/guides/use-window-size-classes) and [layouts](https://developer.android.com/develop/adaptive-apps/guides/canonical-layouts) | Side by side: sideways a rail, two panes from 700 dp (a phone on its side) and three from 1400; upright a bar |

Two cautions. The button studies were done with bare fingers on phones, mostly on level ground;
the one with gloves could be read only as an abstract. And none of this has been tried in a cave
yet: that is the test that counts.

## Side by side

Rebuilt because the ring of quick buttons in Radial was not liked. So there is no
ring, no round button and no "…" in it: what an open survey can do has a button of its own on
the screen it belongs to, and none has to be scrolled to.

- **The places to go** (Shots, Plot, Sketch, Stats) are on every screen of a survey, the sketch too, in the same
  order: along the bottom edge upright, down the left edge sideways, where height is short.
- **Upright** there is one pane, so the shot screen is only the shots, on a large tablet too.
- **Sideways** the shot list stays at the left and what was picked stands beside it, from a window
  700 dp wide, which nearly every phone has. **Shots** puts the list away to give the
  other pane the room, and brings it back. Beside a sketch it starts put away on a phone, in sight on a
  tablet. From 1400 dp there is a third pane.
- **Sideways** and **Upright** at the end of those places turn the screen at once, however the device is held. The app
  otherwise stays upright, so without this button two panes would never
  be seen. The button isn't there when the screen already turns with the device (**Auto turn** on the
  Surveys screen), in a split screen or on a computer.
- **Shots**: what is about the survey is at the top (name, details, instrument), what is about the shots at
  the foot near the thumb (next leg, splays, export, add).
- **Plot**: the four views as words, splays and station names as pictures at the right. No hints lie over the
  drawing; only a picked station, a badly closing loop or something wrong says anything.
- **Sketch**: stroke tools, joining, undo and redo in one group; the three views, scraps, settings and
  sending a picture in another. On a phone the symbols have a whole row, so seven show rather than two,
  with smooth, preset and weight still at the bottom right.
- **Surveys**: stats, import, look and auto turn are in the same bar or rail.

What it costs: on a phone upright the bars leave the drawing 74% of the screen, where Classic leaves 85% and
Radial all of it.

## Radial

Asked for as "a radial interface mode". Read as: no toolbars at all, and the buttons in rings that
open round a finger, a pen or the pointer. Colours, sizes of the list and everything else are
Classic's.

- **Surveys, shot list and plot**: one round button at the bottom right. **Sketch**: two, the tools at the
  left and the symbols at the right, each one ring away. The drawing fills the window behind them,
  and they fade while a line is drawn.
- The Surveys screen and the shot list have the same things the same way: up adds, down is stats, down and
  left is files in or out.
- The plot's 3D and projected views put their own steps on the ring's outer arc (top, level and spin; 5 degrees
  either way and the best bearing), and the ring stays open between them. The compass dial stays on the
  drawing, since it is dragged.
- Statistics has only a way back, and forms keep their buttons beside what is typed.
- **Tap** a round button and tap a button on its ring. **Flick** from it in a button's direction and
  the ring never opens: up from the tools erases, up and right draws again, left undoes. **Rest** on
  it and the ring comes up under the finger, to slide to a button and lift. While a finger is on a
  button its whole name is in the ring's middle.
- In the sketch, the list and the plot the ring also opens **where the hand is**: a tap with two
  fingers, a right click, or a tap with the pen's side button held. Dragging with any of those does
  what it always did.
- The same button is always in the same direction. The tools' middle leads to the symbols, the
  symbols' middle turns over rows A, B and Quick; undo, zoom, weight, preset and smooth leave the ring open.
- **Drawing comes first.** Nothing opens on a press held still. A stroke may start right beside a round
  button and run across one. With a ring open, a stroke beside it closes the ring and is drawn; a
  tap beside it only closes it.

| Finding | Source | Used for |
|---|---|---|
| Round menus of eight are found faster and with fewer errors than a list, since everything is equally near | [Callahan and others 1988](https://sites.umiacs.umd.edu/node/16962) (abstract) | Eight buttons round a middle, 78 dp (12.4 mm) out |
| Errors stay under 10% for eight ways at one or two steps, and grow past that; up, down, left and right are surest | [Kurtenbach and Buxton 1993](https://www.billbuxton.com/MMExpert.html) (12 people) | Never more than eight on a ring; a longer symbol row takes a second turn. Erase, undo and redo are on the axes |
| A mark made without the menu is about 3.5 times faster than picking from it, but people forget them over a break and go back to the menu | [Kurtenbach and Buxton 1994](https://www.billbuxton.com/MMUserLearn.html) | The flick, with the same directions as the ring, so using one teaches the other |
| On a phone, eight at a time gave 0.35% errors one step deep, 2.9% at two, 8.9% at three. Beginners took 5.5 s against 2.8 s for a list and passed it after about 29 uses | [Zheng and others 2018](https://research.google.com/pubs/archive/46567.pdf) | What is used often is one step deep. It is slower at first: see below |
| Holding the pen still to change what it does was the slowest of five ways and the one with most errors; a button for the other hand was fastest | [Li and others 2005](https://www.microsoft.com/en-us/research/publication/experimental-analysis-mode-switching-techniques-pen-based-user-interfaces/) (abstract) | No ring opens on a hold; the tools' button is at the left, for the hand that holds the tablet |
| People rest before they drag as it is: 14 of 789 drags began with over half a second | [Hold and move](https://www.uni-weimar.de/fileadmin/user/fak/medien/professuren/Virtual_Reality/documents/publications/hold-and-move.pdf) | The same: a hold would take about 5 strokes out of 300 |
| A right hand hides what is below and right of the pen, and is fastest towards upper right and lower left; a finger is slowest up and left | [Hancock and Booth 2004](https://www.cs.ubc.ca/labs/imager/th/2003/Hancock2004/Hancock2004.pdf), [Banovic and others 2011](https://www.dgp.toronto.edu/~dearman/papers/2011-MultiTouch-ITS.pdf) | Draw and Erase are up and up right, Edit is down right, More is up left; the outer buttons are on the open side |
| Drawing with a pen, round menus where the pen is took 0.72 to 0.96 s to pick a colour, a palette 1.74 s; with several strokes to a colour the palette may win | [Guimbretière and others 2005](https://core.ac.uk/download/56098159.pdf) (12 people) | The ring where the hand is |
| On a phone a round menu was the fastest of four kinds with four buttons (0.82 s), and with four to twelve it was within 0.04 s of the best, with about 2% errors | [Schwarze 2021](https://hci.rwth-aachen.de/publications/schwarze2021a.pdf) (15 people) | It costs a phone nothing in speed |

How the rings were chosen, and against what, is in [OPTIMIZATION_LOG.md](../OPTIMIZATION_LOG.md).

**Where it is worse than Classic.** Every tool and symbol takes two touches where Classic's bars take
one when the button is in sight, until the flicks are learned. What can be done isn't in sight, so a
new person has to open the rings to find it. Adding a shot by hand is two touches too (or a flick
up, or N). A flick, a two-finger tap and a right click are nowhere on the screen; Drawing settings
says what they do. The buttons on a ring are 8 mm, a little under what thumbs want in gloves.

## Measured on the app's own screens

Phone is 411 x 891 dp, tablet 960 x 600 dp, laptop 1920 x 1080 dp.

| | Classic | Big buttons | Side by side | Night | Radial |
|---|---|---|---|---|---|
| Add button, mm | 6.4 x 6.4 | **14.8 x 11.4** | 9.8 x 6.0 | 14.3 x 9.2 | 8.3 round, on the ring |
| Sketch tools, mm | 6.4 | **8.9** | 6.0 | 7.6 | 8.3 round, on the ring |
| Shots in view: phone, tablet, laptop | 24, 18, 34 | 12, 11, 22 | 23, 15, 32 | 8, 7, 21 | **25**, 16, 32 |
| Room to draw: phone, tablet, laptop | 85%, 85%, 91% | 68%, 79%, 88% | 74%, 43% beside the list (79% without it), 45% beside the list and profile | 72%, 82%, 90% | **100%** |
| The same less the buttons floating over it | 83%, 84%, 91% | 65%, 77%, 88% | 73%, 43%, 45% | 70%, 81%, 90% | **98%, 99%, 99%** |
| Buttons on the sketch screen of a phone | 29 | 29 | 36 | 29 | **3** |
| Touches to pick a tool or symbol, phone and tablet | 1.6, **1.2** | as Classic | as Classic or fewer on a phone, where seven symbols show | as Classic | 2.2, or **1.0** once flicked |
| Words against the page (21 is black on white) | 15.6 | **21.0** | 17.1 | 8.4 | 15.6 |
| Light given off, against an all-white screen | 1.4 to 2.6% | 1.1 to 3.6% | 89 to 92% | **0.5 to 1.4%** | as Classic, or a little less |
| Blue light, against an all-white screen | 1.7 to 2.8% | 1.1 to 3.2% | 85 to 88% | **0.05 to 0.2%** | as Classic, or a little less |

So Big buttons costs half the rows of the shot list and, on a phone, a sixth of the drawing.
Radial gives the drawing everything and asks for a second touch instead. The touches are worked out
for a made-up mix of jobs (symbols most, then undo and the eraser), a dragged symbol row counting as one.

## Any window

Every look fits itself to the window it is given, also while the window changes: a phone either
way up, a tablet, half a split screen, a laptop's window. Specifically:

- **Upright, the shot screen is only the shots**, on a large tablet too, in every look but Night, whose
  shot screen is the map. Side by side shows its other panes only sideways. Upright is what Android
  says of the window, so the keyboard coming up doesn't bring a pane with it.
- Sideways, panes go by the window's width, and so do rails, bars and the sizes of the large numbers,
  never by the kind of device.
- A turned device or a changed window keeps the screen, the sketch and its undo, the plot's view, and the
  place in the shot list: the same shot at the top, or the newest still in view if it was. An open
  ring closes, since its round button has moved.
- The shot table gives each column the room its longest entry needs, and makes the entries
  smaller together when that is still too much. Large figures and titles shrink rather than break.
- A form scrolls while its buttons stay in sight, also with the keyboard open.
- The mouse wheel zooms the plot and the sketch at the pointer; dragging with the right or middle
  button moves the page. On a computer the window isn't locked upright.
- Keys: 1 shots, 2 plot, 3 sketch, 4 stats, N add a shot, + and - zoom, 0 fit, Ctrl+Z undo, Ctrl+Y
  redo; in the sketch D draw, E erase, S select, M move. Next and Done on the keyboard fill in and
  save a typed shot. Android lists them with Search+/ .

The tests that keep it so:

- `LookFitTest`: every screen of every look in ten windows from 360 x 640 to 1920 x 1080 dp, with long
  names, with text at 1.6 times, and every form, also with the keyboard up. Nothing may be off the
  edge, cut off, broken inside a word, overlapping or too small to tap.
- `LookUseTest`: each look used by tapping and by the keyboard alone: every screen reached and left, a
  shot typed in, a window resized in the middle of a sketch; and in Side by side every button by name, wholly in sight, in nine windows.
- `LookTurnTest`: held upright in six sizes, with and without the keyboard, and turned one way and back; two panes on every
  phone sideways.
- `RingUseTest`: the Radial sketch with a finger, a pen and a mouse, sent as Android's own touch events, on a
  phone, a tablet and a laptop's window: strokes drawn wherever a ring could open, after a rest of 0.7 s
  and across the round buttons; every tool and symbol tapped; flicks up to 15 degrees off; the ring where the
  hand is, in the corners too. `RingShapeTest`: no button off the screen or under the same finger as another.
- `LookColourTest`: the contrast of every pair of colours; no blue in Night; ink on paper.
- `ShortcutTest`: the keys.
