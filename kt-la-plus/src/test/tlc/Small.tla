---- MODULE Small ----
EXTENDS Integers
VARIABLE at
One == at = 0
Two == at \in {0, 5}
Up == at < 9 /\ at' = at + 1
Jump == \E n \in 1..2 : at < 3 /\ at' = at + n
Spec == One /\ [][Up]_at
SpecTwo == Two /\ [][Up]_at
SpecJump == One /\ [][Jump]_at
Near == at < 4
Other == [name |-> "x"]
====
