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

  // The refinement from the test, as well as the one from the assignment, is discarded:  after
  // the assignment, `boxes[h.index()]` might denote a different element.
  void methodCallInIndexWithExistingRefinement(
      FieldWriteMethodCallIndex[] boxes, FieldWriteMethodCallIndex h) {
    if (boxes[h.index()].value != null) {
      boxes[h.index()].value = new Object();
      // :: error: [dereference.of.nullable]
      boxes[h.index()].value.toString();
    }
  }

  static class StringBox {
    @Nullable String value;

    @Pure
    int index() {
      return value == null ? 0 : 1;
    }
  }

  // If `other` is `h` and `boxes[1].value` is null, then the assignment changes `h.index()`, after
  // which `boxes[h.index()]` denotes `boxes[1]`.  The refinement from the test must be discarded,
  // even though a `StringBox[]` and a `String` cannot be aliases.
  void writeChangesIndexOfOtherRefinement(StringBox[] boxes, StringBox h, StringBox other) {
    if (boxes[h.index()].value != null) {
      other.value = "x";
      // :: error: [dereference.of.nullable]
      boxes[h.index()].value.toString();
    }
  }

  // `s.length()` does not read the field `value`, so the refinement is kept.
  void stringLengthInIndex(StringBox[] boxes, String s) {
    boxes[s.length()].value = "x";
    boxes[s.length()].value.toString();
  }

  // If `h` is `boxes[1]` and `h.value` is "a", then the assignment changes `h.value.length()`,
  // after which `boxes[h.value.length()]` might denote a different element.
  void lengthOfAssignedFieldInIndex(StringBox[] boxes, StringBox h) {
    if (h.value != null) {
      boxes[h.value.length()].value = "xyz";
      // :: error: [dereference.of.nullable]
      boxes[h.value.length()].value.toString();
    }
  }

  // An index that reads no field is not changed by the assignment, so the refinement is kept.
  void writeKeepsRefinementWithLiteralIndex(StringBox[] boxes, StringBox other) {
    if (boxes[0].value != null) {
      other.value = "x";
      boxes[0].value.toString();
    }
  }

  // `h.index()` reads `value`, so after `h.value` is written, `arr[h.index()]` might denote a
  // different element, which might be null.
  void writeChangesIndexOfArrayElementRefinement(
      @Nullable Object[] arr, StringBox h, Object nonNull) {
    arr[h.index()] = nonNull;
    h.value = "x";
    // :: error: [dereference.of.nullable]
    arr[h.index()].toString();
  }

  // An index that reads no field is not changed by the field write, so the refinement is kept.
  void writeKeepsArrayElementRefinementWithLiteralIndex(
      @Nullable Object[] arr, StringBox h, Object nonNull) {
    arr[0] = nonNull;
    h.value = "x";
    arr[0].toString();
  }

  static class Base {
    Object @Nullable [] arr;
  }

  static final class Left extends Base {}

  static final class Right extends Base {}

  // `holder` cannot be an element of `boxes`, so assigning the field `arr` of an element does not
  // change `holder.arr`, and the refinement is kept.
  void indexReadsFieldOfNonAliasingReceiver(Left[] boxes, Right holder) {
    if (holder.arr != null) {
      boxes[holder.arr.length].arr = new Object[] {new Object()};
      boxes[holder.arr.length].arr.toString();
    }
  }
}
