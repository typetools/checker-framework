// At a call that passes several arguments to a varargs formal parameter, a `@SideEffectsOnly`
// annotation that lists an element of the parameter side-effects the corresponding argument.

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

public class SideEffectsOnlyVarargs {

  static class Box {
    @Nullable Object content;
  }

  @SideEffectsOnly("#1[0]")
  static void clearFirst(Box... boxes) {
    boxes[0].content = null;
  }

  void clearsArgument(Box b, Box other) {
    b.content = new Object();
    clearFirst(b, other);
    // :: error: (dereference.of.nullable)
    b.content.toString();
  }

  void doesNotClearOtherArgument(Box b, Box other) {
    b.content = new Object();
    clearFirst(other, b);
    b.content.toString();
  }
}
