# Record silent sentences

The Dictation tab records earbud motion while you silently mouth a sentence, and stores it with the words. **It does not turn motion into text.** QuietCue has no sentence decoder, and its command recognition does not use these recordings.

## Record a sentence

1. Follow the [phone setup](ANDROID.md) first. Wear both Buds, keep your head still and put the phone within reach.
2. Open **Dictation** and choose **Guided Training** to follow prompts, or **Free Dictation** to use your own sentences.
3. Choose **Hold** or **Tap to toggle**. Under **Earbud fit**, say whether you have reinserted the Buds since the last session.
4. Tap **Start session** and read the access notice before you choose **Begin**. Recording does not start yet.
5. Hold the button, or tap it once. Keep still during **Preparing**. When you see **Capturing**, mouth the sentence without using your voice. Wait a moment after the last word, then release or tap **Stop**.

After a good guided recording, the next prompt appears. If a recording is too short, loses data or has too much head movement, the app excludes it and keeps the same prompt. **Retry last** excludes the previous recording and brings its sentence back. **Skip** moves on without recording.

In Free Dictation, type the words you mouthed and choose **Save for training**. This only labels the recording. **Exclude recording** marks it as unused but keeps the file.

**Pause** ends the session. Leaving the app also ends it and excludes any recording in progress. Your place in the prompts is saved.

## Prompt sets

The prompts come from [100 everyday sentences](src/main/assets/sentences.tsv).

| Set | Prompts |
| --- | --- |
| Pilot | 30 training sentences, each shown twice |
| Training | All 80 training sentences |
| Validation | 10 training sentences and 10 others |
| Test | 10 different training sentences and 10 others |

Each round has its own order. Keep Validation and Test recordings out of training if you use them to measure a model.

## Access to head tracking

You approve access once per session, but **each recording briefly lets every app on the phone register for head tracking**. QuietCue restores the restriction after the first sample. Apps that registered in that time can keep receiving data. Read the [access risks](ANDROID.md) before you start.

## Storage and export

Recordings stay in QuietCue's private app storage, separate from command sessions. Each one has its own folder in `files/dictation/`.

- `events.csv` has the raw rotation and angular velocity samples with their timestamps.
- `take.json` has the sentence, date and time, session, earbud fit, timing, sample rate, quality result and state. Use only recordings whose state is `accepted`.

Choose **Export dictation** to save a ZIP where you want it. **The ZIP contains every recording, including excluded ones, and any sentences you typed.** QuietCue has no internet permission. If you pick a cloud folder, that service receives the file.

The app cannot delete individual recordings. Clearing its storage or uninstalling it deletes all of them, along with your command training.

## Limits

- Dictation needs the same phone and earbud support as the rest of QuietCue.
- The capture times mark button and app events. They do not show exactly when your mouth started or stopped moving.
- The quality check finds missing data and large head movements. It cannot tell whether you mouthed the right words.
