<div align="center">

<img src="docs/icon.png" alt="'Member Berries icon: three berries and a rewind button" width="160">

# 'Member Berries

**Your day, month or year, picked from Immich and cut into a video by Snippy.**

</div>

## What it does

1. Connect to your Immich server with an API key.
2. Pick a day, a month, a year or any dates, and how much you want (a taste, a bowl, a punnet or the lot).
3. It picks the good bits, spread across the whole time: some from every month, day or outing, weighted by how much
   happened. Near-duplicates and bursts count once; screenshots, blurry and dark shots are left out.
4. Tap to leave one out, hold to swap it for another from the same moment.
5. **Auto-cut in Snippy** opens Snippy's AutoCut with everything loaded, in date order and titled, ready for a song.
   **Just import** puts them in a new Snippy project.

## Install

Get **MemberBerries.apk** from the [latest release](https://github.com/wellsey001/member-berries/releases/latest), or
from Knock-Off. You'll also want [Snippy](https://github.com/wellsey001/snippy/releases/latest) 1.0.3 or newer.

## Immich API key

In Immich: your profile picture → **Account Settings** → **API Keys** → **New API Key**. It needs to view and download
your photos (`asset.read`, `asset.view`, `asset.download`), or give it all permissions.
