// Each loop is a cycle of empty blocks in the control flow graph.  This test ensures that building
// and analyzing the control flow graph terminates.
class InfiniteLoopOfEmptyBlocks {
  void foo() {}

  void continueLoop() {
    for (; ; ) {
      continue;
    }
  }

  void nestedContinueLoop() {
    outer:
    for (; ; ) {
      for (; ; ) {
        continue outer;
      }
    }
  }

  void continueLoopAfterIf(boolean b) {
    if (b) {
      foo();
    }
    for (; ; ) {
      continue;
    }
  }
}
