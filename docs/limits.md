# What a pass does not prove

The [readme](../README.md#what-a-pass-does-not-prove) has the short version. This page has all the limits.

## The spec

- A pass covers only what you wrote. It says nothing about events that are missing, or about more items than the spec has.
- States must be immutable and compare by value. Use `data class` and `sealed` types with every value in the constructor. If `equals` ignores a difference, the states behind that difference are not checked, and the check can take very long.
- Do not read the order of a `Set` or `Map`, for example with `first()`. kt-la compares up to 100,000 other orders and reports `NOT_REPEATABLE` if they matter. Beyond that it can miss one, and the printed result says so. Print the result to see it. An order that `toString` does not show is not found.
- Do not change a state in place. Most changes are reported as `NOT_REPEATABLE`, but not a change that is undone, or that `toString` does not show.
- Do not use time, random numbers or outside variables. `enabled` and `action` blocks run twice to find them. The other blocks do not.
- An `eventually` that already holds wherever `after` holds passes without a warning.
- `guaranteed` is your assumption. Nothing checks that the server really answers.

## The code

- Work that is still running when `on` and `observe` return is not seen. If `observe` waits, it can hide that the screen was wrong for a moment, and if it reads values before and after it waits, the result can mix two moments.
- Each transition runs along its shortest way and once more in a long run. A bug that needs another way, and that `observe` does not show, can be missed. With `fewStarts` there is only the long run, and an earlier step can hide a bug. See [states that look the same](real-code.md#states-that-look-the-same).
- The order that a failure of the long run shows is not always the shortest one.
- Only actions that the spec allows are tried. To check that the code refuses something, add an action that keeps the state.
- `guaranteed` and `eventually` are not checked in the code.
- A bug can stay hidden if runs share something, such as a coroutine scope that one of them cancels.
- Cancellation passes through `checkCode` unchanged. If something hides it, such as a `launch`, the check did not finish but the test passes.
