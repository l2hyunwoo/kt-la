---- MODULE Argument ----
EXTENDS Naturals
VARIABLE x
Send(n) == x < 3 /\ x' = n + 1
Spec == x = 0 /\ [][Send(x)]_x
====
