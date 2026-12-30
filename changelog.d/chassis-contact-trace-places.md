release: with-next
gameplay: untested

### Tools

- The chassis contact trace now measures every collision box at the place it has on that tick, the upper half and the slanted ends included. Before, those boxes could be measured where they had been earlier. A box whose place can't be read says `POSE_UNKNOWN`.
