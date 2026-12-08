# Delta spec: pager-pages (NEW; no prior spec exists)

## Requirements

### R1. Page order and ids
The pager order MUST be [pad][VNC screen][native][Inicio/camp][laderas...]. Ids: camp 0, laderas 1.., pad -1, `SCREEN_PAGE` -2, `NATIVE_PAGE` -3. Only the id<->index mapping in `PagerPages` changes; existing tests that identify pad as -1 MUST still hold.

### R2. Presence gates
Each of pad, screen and native is included only when its flag is true: pad = `PcState.Online && pcLinkEnabled`, screen = `ScreenState.Online && pcLinkEnabled`, native = PC online && pcLinkEnabled. With the switch off, none of the three is present and the pager is [Inicio][laderas].

### R3. Navigation
`back()` from any page with id < 0 MUST go to the camp. `showPage` MUST resolve NATIVE_PAGE like the other special pages. The current page MUST NOT be persisted.

### R4. Touch isolation
The native page MUST NOT consume touches meant for the pager's horizontal swipe at its edges, and the camp's gestures MUST exclude the native area as they do pad/screen.

### R5. Lazy VNC
The VNC session MUST be dialled only while the screen page is current or adjacent; otherwise it MUST be closed or not opened.

### R6. Settings copy
The Settings text for the switch MUST describe that off stops the PC link, VNC and PC pushes, and MUST mention the pad, VNC and native pages.

## Scenarios

S1. Given pad, screen and native all present, Then pageAt(0)=-1, pageAt(1)=-2, pageAt(2)=-3, pageAt(3)=0, pageAt(4)=1.
S2. Given only native present, Then pageAt(0)=-3, pageAt(1)=0 and indexOf round-trips for every id.
S3. Given the switch off, Then no id < 0 resolves and indexOf(0)=0.
S4. Given native is current, When back() is called, Then the camp (0) is shown.
S5. Given Inicio is current and screen is not adjacent, Then no VNC dial occurs; When the user swipes next to the screen page, Then the dial starts.
S6. Given the PC goes offline while native is current, Then the pager falls back to a valid page without crash.
S7. Given the Settings screen, Then the new copy is shown (string assertion).

## Testability
`PagerPages` is pure: table-driven unit tests over all 8 boolean combinations.
