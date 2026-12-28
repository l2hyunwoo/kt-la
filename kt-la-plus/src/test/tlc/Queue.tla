---- MODULE Queue ----
(* Users share a printer. The printer takes the oldest job, and a user can cancel an own job that still waits. *)
EXTENDS Naturals, Sequences, TLC
CONSTANT Users
VARIABLES waiting, user, printed

Job(u, n) == [owner |-> u, pages |-> n]

Init == waiting = <<>> /\ user = [u \in Users |-> "idle"] /\ printed = {}

Send(u, n) ==
  /\ user[u] = "idle"
  /\ waiting' = Append(waiting, Job(u, n))
  /\ user' = [user EXCEPT ![u] = "waits"]
  /\ UNCHANGED printed

PrintOldest ==
  /\ waiting # <<>>
  /\ LET job == Head(waiting) IN
       /\ user' = [user EXCEPT ![job.owner] = "done"]
       /\ printed' = printed \cup {job}
  /\ waiting' = Tail(waiting)

Cancel(u) ==
  /\ user[u] = "waits"
  /\ waiting' = SelectSeq(waiting, LAMBDA job : job.owner # u)
  /\ user' = [user EXCEPT ![u] = "idle"]
  /\ UNCHANGED printed

\* A cancelled job is refused, and nothing changes.
CancelLate(u) == user[u] = "done" /\ UNCHANGED <<waiting, user, printed>>

Next == PrintOldest \/ \E u \in Users : Cancel(u) \/ CancelLate(u) \/ \E n \in 1..2 : Send(u, n)
Spec == Init /\ [][Next]_<<waiting, user, printed>>
Perms == Permutations(Users)
NoneTwice == \A a, b \in printed : a.owner = b.owner => a = b
FirstWaits == printed = {}
Owners == {job.owner : job \in printed}
====
