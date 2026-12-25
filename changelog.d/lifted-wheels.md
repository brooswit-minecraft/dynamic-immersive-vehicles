release: with-next
gameplay: untested

### Quads and other short vehicles

- A quad that reverses hard with the steering at full lock no longer keeps pushing its own back into the air. The limit that keeps a vehicle from tipping over was worked out with all its wheels on the ground. Once its rear or front wheels lift, the pull or the braking that lifts them now gets weaker the further it leans, and comes back when the wheels are down.
- Nothing changes while a vehicle stands on its front and its rear wheels, and your own `driveForce` and `brakeForce` values still count exactly as written, also for wheelies.
