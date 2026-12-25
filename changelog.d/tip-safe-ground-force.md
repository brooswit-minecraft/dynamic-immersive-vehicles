release: experimental
gameplay: untested

### Quads no longer rear up

- Light, short vehicles such as quads now get a default engine and brake force that suits their weight, so they stay on their wheels when they pull away and brake. Cars, trucks and buses drive as before, and any `driveForce` or `brakeForce` in your settings file is still used exactly as written.
- If you typed the old 8000 and 12000 forces into your settings file yourself, remove them, or the quad keeps rearing.

Partly verified, by scripted drives only: a test client drove the official pack V29's seven ground vehicles straight ahead on flat ground and braked. That build was the one just before the last correction here, which didn't change these vehicles' limits. The quad leaned 8° at most instead of 36°, and the six heavier vehicles drove as before. From about 7.5 blocks per second the quad needs about 7 blocks to stop, against 2 without DIV. Nobody has driven it by hand, and slopes, natural ground, hard braking in reverse and vehicles from other packs aren't covered.
