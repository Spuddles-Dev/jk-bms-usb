# Synthetic configuration fixtures

These are independently packed from `archive/en_US.json` frame 04 with Python `struct`, not produced by the Kotlin encoder. They are not hardware captures. The read payload moves discharge undertemperature bytes to 290–291, inserts distinct enable flags at 281–289 and a reserved sentinel at 292. The write frame uses counter 127, discharge undertemperature at 281–282 and zero reserved bytes 283–292. Capacity 19999.999 exercises a raw integer that cannot be represented exactly by the Float model. No default battery settings are recommended by these fixtures.
