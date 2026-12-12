import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.nonempty.qual.NonEmpty;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// The Non-Empty Checker unrefines aliases at a side effect.  A call in the right-hand side of an
// assignment does not change the value that the assignment stores, so comparing the assignment
// refines its target.
class AssignmentInComparison {

  // Not side-effect-free.
  List<String> newList() {
    return new ArrayList<>();
  }

  // Not side-effect-free.
  @NonEmpty
  List<String> makeNonEmpty() {
    List<String> result = new ArrayList<>();
    result.add("x");
    return result;
  }

  static class Holder {
    List<String> list = new ArrayList<>();
  }

  // The call might change the abstract value of the object that `h` denotes, but `h` still denotes
  // the same object, so the assignment refines `h.list`.
  void callInRhsOfFieldAssignment(Holder h) {
    h.list = makeNonEmpty();
    @NonEmpty List<String> m = h.list;
  }

  void callInRhs(@NonEmpty List<String> ne) {
    List<String> l;
    if ((l = newList()) == ne) {
      @NonEmpty List<String> m = l;
    }
  }

  // The call in the rhs might change the abstract value of the list that `slots` denotes, but not
  // which array `slots` denotes, so it does not change which element the assignment stores into.
  void callInRhsArrayElementTarget(List<String>[] slots, @NonEmpty List<String> ne) {
    if ((slots[0] = newList()) == ne) {
      @NonEmpty List<String> m = slots[0];
    }
  }

  // Not side-effect-free.
  static List<String> clearAndReturn(List<String> l) {
    l.clear();
    return l;
  }

  // The call in the right operand might empty the list that `a` denotes, after the left operand
  // reads `a`.  The qualifier that `a` had when it was read does not hold for `b`.
  void callInRightOperandChangesLeftOperand(List<String> a) {
    if (a.isEmpty()) {
      return;
    }
    List<String> b;
    if (a == (b = clearAndReturn(a))) {
      // :: error: [assignment]
      @NonEmpty List<String> m = b;
    }
  }

  static List<String> shared = new ArrayList<>();

  // Callers must make `shared` non-empty first.
  @SuppressWarnings("nonempty")
  @Pure
  static @NonEmpty List<String> nonEmptyShared() {
    return shared;
  }

  // The call in the right operand might empty the list that the left operand evaluated to, even
  // though the left operand is a call whose receiver and arguments cannot change.
  void callInRightOperandChangesResultOfLeftOperand() {
    List<String> b;
    if (nonEmptyShared() == (b = clearAndReturn(shared))) {
      // :: error: [assignment]
      @NonEmpty List<String> m = b;
    }
  }

  // A reassignment of `a` in the right operand does not change the list that `a` denoted when the
  // left operand read it.
  void reassignmentInRightOperand(List<String> a, List<String> c) {
    if (a.isEmpty()) {
      return;
    }
    List<String> b;
    if (a == (b = (a = c))) {
      @NonEmpty List<String> m = b;
    }
  }

  // Final, so that no subclass of `Source` can implement `List`.
  static final class Source {
    int counter;

    @SideEffectsOnly("this.counter")
    List<String> getList() {
      counter++;
      return new ArrayList<>();
    }
  }

  // The call in the right operand side-effects only an int field of `source`, which cannot be the
  // list that `a` denotes.
  void sideEffectsOnlyPrimitiveFieldOfOtherObject(@NonEmpty List<String> a, Source source) {
    List<String> b;
    if (a == (b = source.getList())) {
      @NonEmpty List<String> m = b;
    }
  }

  static class CountingList extends ArrayList<String> {
    int counter;

    @SideEffectsOnly("this.counter")
    List<String> getList() {
      counter++;
      return new ArrayList<>();
    }
  }

  // The call in the right operand side-effects an int field of `cl`, which might be the list that
  // `a` denotes.
  void sideEffectsOnlyPrimitiveFieldOfOperand(@NonEmpty List<String> a, CountingList cl) {
    List<String> b;
    if (a == (b = cl.getList())) {
      // :: error: [assignment]
      @NonEmpty List<String> m = b;
    }
  }
}
