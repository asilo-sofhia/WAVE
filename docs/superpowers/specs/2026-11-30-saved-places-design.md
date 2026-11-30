# Saved Places: one admin phone, several places

**Status:** approach 1 chosen by the user (2026-11-30). Design awaiting approval. Nothing is built yet.

## Changes after merging main (2026-11-30)
Main added admin requests through the server, an admin tools page and an admin intro, and removed the debug bypass.
Where it differs from the text below, this section wins:
- Wi-Fi radar and the admin tools open only for a place with a valid ID card, so a waiting place can't build its list yet.
- There is no debug bypass and no scratch list.
- Admin tools have "Switch or add a place" and "Remove this place".
- A card that arrives from the server installs on its place without changing which place is logged in.
- An older build's setup is not carried over if another place already uses the old key.

## Why
One admin phone must be able to "log in" to different places, for example **Admin: Sofhia, Place: universe2**,
and later Royale Hotel or Pearl Residence. Each place has its own key and its own access points.

Today the phone holds exactly one admin key, one ID card and one approved/blocked list. Changing places means
removing the admin, which deletes the key, and the old list stays behind for the next place.

## Goals
1. The phone keeps several places. Tapping one logs in to it.
2. Each place has its own key, request, ID card, approved list, blocked list and campus provider.
3. Manage registry and Admin Scan show and change only the logged-in place's access points.
4. Publishing uses the logged-in place's card, key and list.
5. Updating the app keeps what the phone has now.

## Non-goals
- No usernames, passwords or server accounts. "Log in" means choosing a saved place.
- No unlock when switching places. Publishing still asks for fingerprint or screen lock.
- Not a barrier between two people who share one phone and its screen lock.
- Hiding published lists. Every user phone still downloads every place's list.
- Moving keys between phones.

## Anti-goals
- One place's access points must never be published under another place.
- Adding or removing a place must never change another place's key, card or list.
- The update must not lose the key, request or card already on the phone.

## Constraints
- No change to `docs/CONTRACT.md`, the server, the ID card format or the signing tool.
- No new libraries. No change to `model/`, `data/Repositories.kt`, `libs.versions.toml` or the manifest.
- CLAUDE.md rules apply: a `@Preview` for each screen state, 48dp touch targets, never color alone.

## Approaches considered
| Approach | Trade-off |
|---|---|
| **1. Saved places, one key each** (chosen) | Each place is separate. More work: storage, a places list, and carrying over today's setup. |
| 2. One key shared by all places, several cards | Less work, but no key per place. Losing the key loses every place. |
| 3. Username and password login | Needs server accounts, which are out of scope. The ID card already proves who may publish. |

## Design

### Screen: Manage registry (before the lists)
With no saved place, it shows today's "Become a place admin" form (name, place ID, Create request).
With saved places, it shows:

```
Your places
  (check) Sofhia - universe2           Waiting for ID card   <- Logged in
          <admin> - Royale Hotel       Ready
  + Add a place
  [ Open Manage registry ]
```

- **Tap a place:** log in to it. The choice survives app restarts.
- **Logged-in place** shows an icon and the words "Logged in".
- **Status per place:** Waiting for ID card, Ready, Expired, Not valid yet. Each has an icon and text.
- **Open Manage registry** works only when the logged-in place is Ready. The debug bypass stays in debug builds.
- **Share, copy, scan, paste** act on the logged-in place. The request stays available after the card is
  installed, so the owner can renew a card without a new key.
- **Remove a place:** after a confirmation, deletes that place's key, request, card and list from this phone.
  Its published list stays on the server. No place is logged in until the admin taps another.

### Adding a place
Enter admin name and place ID. The phone makes a new key for that place, saves the request and logs in to it.
A place ID already on the phone is refused: "universe2 is already on this phone."

### Installing an ID card (Scan QR or paste)
The card goes to the saved place whose **key and place ID** both match, and the phone logs in to that place.
A newer card for the same place and key replaces the old one. A card that matches no saved place is refused:
- key matches no saved place: "This ID card was made for another phone."
- key matches, place ID differs: "This ID card is for a different place. Add that place first."

### Lists
- Manage registry and Admin Scan show the logged-in place's name at the top.
- Approve and Block write to that place's list. With no place logged in they are off, with the reason shown.
- A place may build its list while waiting for its card (from Wi-Fi radar). It can't publish until Ready.
- After a switch, no open screen may keep reading or writing the previous place's list.
- The signal readings gathered on the radar stay shared: they are measurements, not decisions.

### Publishing
Unchanged for the admin: confirm, unlock, upload. The card, key and list are fixed to one place when Publish
is tapped, so a later switch can't mix them.

### Carrying over today's setup (once, on first start)
- The saved enrolment becomes the first place and is logged in. Its place ID comes from the ID card if one is
  installed, otherwise from the request.
- It keeps its existing key (the Keystore name can't be changed).
- The existing list moves to that place.
- Old files are removed only after the new ones are saved. An interrupted run is safe to repeat.

### Errors
- No screen lock: today's "Set a screen lock" message.
- Screen lock removed: Android invalidates every admin key. Each place then has to be removed and added again.
- A damaged saved place is skipped. The others still work.

### Tests
Unit tests cover: separate keys and lists per place; card routing (match, wrong place, other phone); switching;
publishing with the logged-in place only; removing one place; carrying over the old setup.
Phone check: add two places, switch, publish each, confirm each server list holds only its own access points.

## Left to the builder (my calls, open to correction)
1. Removing a place also deletes its list.
2. The old single list moves to the carried-over place, even though it doesn't record which place it was
   surveyed for. The admin should check or clear it before the first publish.
3. Approve and Block are off when no place is logged in. (Debug builds with the bypass keep a scratch list.)
4. One saved entry per place ID, so one admin name per place on a phone.
5. No limit on the number of places. They are listed in the order added.
6. File layout and Keystore key names.
7. Phase 6's "ID card revoked" state, when built, applies per place.
