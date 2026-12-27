release: with-next
gameplay: untested

### Vehicles nobody is near

- A vehicle in a place that is loaded but not simulated, because no player is near enough, waits where it is and goes on as before when somebody comes near. Before, it got a new physics body every second tick for as long as nobody came, which cost server time and moved it in short steps. A trailer behind a waiting vehicle stands still with it.
