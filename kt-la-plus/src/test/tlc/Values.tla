---- MODULE Values ----
EXTENDS Integers, Sequences, TLC
CONSTANT M
VARIABLES int, text, record, set, seq, fun, empty, flag, model
Init ==
  /\ int = -3
  /\ text = "a\nb\t\"c\" \\ ] -> [ 한글 <<"
  /\ record = [x_1 |-> {1, 2}, y |-> [z |-> "}"]]
  /\ set = {<<1, "x">>, <<2, "y">>}
  /\ seq = <<<<>>, {}, <<1>>>>
  /\ fun = (M :> 1 @@ -1 :> 2)
  /\ empty = [x \in {} |-> x]
  /\ flag = TRUE
  /\ model = M
Set(v, w) == flag /\ flag' = FALSE /\ seq' = <<v, w>> /\ UNCHANGED <<int, text, record, set, fun, empty, model>>
Spec == Init /\ [][\E v \in {<<1, "a, (b)">>} : Set(v, M)]_<<int, text, record, set, seq, fun, empty, flag, model>>
====
