// Test case for https://github.com/typetools/checker-framework/issues/8621 .
// A field write must not refine the field of an element whose index contains a method call that
// might read the field:  afterward, the same expression might denote a different element.

import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Pure;

public class FieldWriteMethodCallIndex {

  @Nullable Object value;

  @Pure
  int index() {
    return value == null ? 0 : 1;
  }

  // If `h` is `boxes[0]` and both values are null, then the assignment writes `boxes[0].value`,
  // after which `boxes[h.index()]` denotes `boxes[1]`, whose value is still null.
  void methodCallInIndex(FieldWriteMethodCallIndex[] boxes, FieldWriteMethodCallIndex h) {
    boxes[h.index()].value = new Object();
    // :: error: [dereference.of.nullable]
    boxes[h.index()].value.toString();
  }

  // A literal index does not read the field, so the refinement is kept.
  void literalIndex(FieldWriteMethodCallIndex[] boxes) {
    boxes[0].value = new Object();
    boxes[0].value.toString();
  }
}
