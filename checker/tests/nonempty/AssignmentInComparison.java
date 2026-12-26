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
  List<String> sameList(List<String> l) {
    return l;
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
    if ((l = sameList(ne)) == ne) {
      @NonEmpty List<String> m = l;
    }
  }

  // The call in the rhs might change the abstract value of the list that `slots` denotes, but not
  // which array `slots` denotes, so it does not change which element the assignment stores into.
  void callInRhsArrayElementTarget(List<String>[] slots, @NonEmpty List<String> ne) {
    if ((slots[0] = sameList(ne)) == ne) {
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
    List<String> getList(List<String> l) {
      counter++;
      return l;
    }
  }

  // The call in the right operand side-effects only an int field of `source`, which cannot be the
  // list that `a` denotes.
  void sideEffectsOnlyPrimitiveFieldOfOtherObject(@NonEmpty List<String> a, Source source) {
    List<String> b;
    if (a == (b = source.getList(a))) {
      @NonEmpty List<String> m = b;
    }
  }

  static class OpenSource {
    int counter;

    @SideEffectsOnly("this.counter")
    List<String> getList(List<String> l) {
      counter++;
      return l;
    }
  }

  // A subclass of `OpenSource` might implement `List`, so `source` might be the list that `a`
  // denotes.
  void sideEffectsOnlyPrimitiveFieldOfNonFinalObject(@NonEmpty List<String> a, OpenSource source) {
    List<String> b;
    if (a == (b = source.getList(a))) {
      // :: error: [assignment]
      @NonEmpty List<String> m = b;
    }
  }

  static class CountingList extends ArrayList<String> {
    int counter;

    @SideEffectsOnly("this.counter")
    List<String> getList(List<String> l) {
      counter++;
      return l;
    }
  }

  // The call in the right operand side-effects an int field of `cl`, which might be the list that
  // `a` denotes.
  void sideEffectsOnlyPrimitiveFieldOfOperand(@NonEmpty List<String> a, CountingList cl) {
    List<String> b;
    if (a == (b = cl.getList(a))) {
      // :: error: [assignment]
      @NonEmpty List<String> m = b;
    }
  }

  // The right operand writes a field of `cl`, which might be the list that `a` denotes.
  void fieldWriteInRightOperandOfOperand(
      @NonEmpty List<String> a, CountingList cl, List<String> c) {
    List<String> b;
    if (a == (b = ((cl.counter = 0) == 0 ? c : c))) {
      // :: error: [assignment]
      @NonEmpty List<String> m = b;
    }
  }

  static class CountingException extends Exception {
    int counter;
  }

  static class CountingException1 extends CountingException {}

  static class CountingException2 extends CountingException {}

  static void mightThrow() throws CountingException1, CountingException2 {}

  // The right operand writes a field of `e`.  A subclass of either alternative of the union type
  // of `e` might implement `List`, so `e` might be the list that `a` denotes.
  void fieldWriteInRightOperandOfUnionTypedHolder(@NonEmpty List<String> a, List<String> c) {
    try {
      mightThrow();
    } catch (CountingException1 | CountingException2 e) {
      List<String> b;
      if (a == (b = ((e.counter = 0) == 0 ? c : c))) {
        // :: error: [assignment]
        @NonEmpty List<String> m = b;
      }
    }
  }

  // The right operand writes a field of `source`, which cannot be the list that `a` denotes.
  void fieldWriteInRightOperandOfOtherObject(
      @NonEmpty List<String> a, Source source, List<String> c) {
    List<String> b;
    if (a == (b = ((source.counter = 0) == 0 ? c : c))) {
      @NonEmpty List<String> m = b;
    }
  }

  static class MarkedList extends ArrayList<String> {
    Object marker = "";
  }

  // The assignment in the left operand writes a field of `p` after it reads `a`, and `p` might be
  // the list that `a` denotes.
  void fieldWriteByAssignmentInLeftOperand(@NonEmpty List<String> a, MarkedList p, List<String> b) {
    if ((p.marker = a) == b) {
      // :: error: [assignment]
      @NonEmpty List<String> m = b;
    }
  }

  // Final, so that no subclass of `State` can implement `List`.
  static final class State {
    Object marker = "";
  }

  static class BackedList extends ArrayList<String> {
    // The size of a subclass might depend on `state.marker`.
    final State state = new State();
  }

  // The assignment in the left operand writes a field of `p.state` after it reads `a`.  No object
  // is both a State and a List, but `p` might be the list that `a` denotes, whose size might depend
  // on `p.state`.
  void fieldWriteThroughFieldByAssignmentInLeftOperand(
      @NonEmpty List<String> a, BackedList p, List<String> b) {
    if ((p.state.marker = a) == b) {
      // :: error: [assignment]
      @NonEmpty List<String> m = b;
    }
  }

  static class LabeledList extends ArrayList<String> {
    String label = "";
  }

  @SideEffectsOnly("#1")
  static List<String> echo(Object value, List<String> alias) {
    return alias;
  }

  // The call side-effects only the String that `a.label` holds, which is immutable.  The call does
  // not reassign `a.label`, nor modify the list that `a` denotes.
  void sideEffectsOnlyImmutableObjectInField(@NonEmpty LabeledList a) {
    List<String> b;
    if (a == (b = echo(a.label, a))) {
      @NonEmpty List<String> m = b;
    }
  }

  // The call side-effects only the String that `s` denotes, which is immutable.
  void sideEffectsOnlyImmutableObjectInLocal(@NonEmpty List<String> a, String s) {
    List<String> b;
    if (a == (b = echo(s, a))) {
      @NonEmpty List<String> m = b;
    }
  }

  // The call side-effects only the `Class` object that `LabeledList.class` denotes, which it cannot
  // modify.  Unlike an annotation that names the class itself, `#1` does not permit writes to the
  // static fields of `LabeledList`, so the call modifies no object.
  void sideEffectsOnlyClassLiteral(@NonEmpty List<String> a) {
    List<String> b;
    if (a == (b = echo(LabeledList.class, a))) {
      @NonEmpty List<String> m = b;
    }
  }

  // The call side-effects only a fresh array that holds no existing object, so it cannot modify the
  // list that `a` denotes.
  void sideEffectsOnlyFreshArray(@NonEmpty List<String> a) {
    List<String> b;
    if (a == (b = echo(new Object[0], a))) {
      @NonEmpty List<String> m = b;
    }
  }

  // The call side-effects a fresh array that holds the list that `a` denotes, so it might modify
  // that list.
  void sideEffectsOnlyFreshArrayHoldingOperand(@NonEmpty List<String> a) {
    List<String> b;
    if (a == (b = echo(new Object[] {a}, a))) {
      // :: error: [assignment]
      @NonEmpty List<String> m = b;
    }
  }

  static String note = "";

  @SideEffectsOnly("AssignmentInComparison.note")
  static List<String> setNoteAndReturn(List<String> l) {
    note = "set";
    return l;
  }

  // The call reassigns the static field `note`, but it does not modify the object that `note` held
  // nor any other object, such as the list that `a` denotes.
  void sideEffectsOnlyReferenceStaticField(@NonEmpty List<String> a, List<String> c) {
    List<String> b;
    if (a == (b = setNoteAndReturn(c))) {
      @NonEmpty List<String> m = b;
    }
  }

  static class Counter {
    static Integer count = 0;

    static List<String> lists = new ArrayList<>();
  }

  @SideEffectsOnly("AssignmentInComparison.Counter.count")
  static List<String> tickAndGet(List<String> l) {
    Counter.count++;
    return l;
  }

  // The call in the right operand side-effects only a static field of boxed primitive type.  The
  // call cannot modify the object that the field holds, which is immutable, so it modifies no
  // object.
  void sideEffectsOnlyBoxedStaticField(@NonEmpty List<String> a) {
    List<String> b;
    if (a == (b = tickAndGet(a))) {
      @NonEmpty List<String> m = b;
    }
  }

  @SideEffectsOnly("AssignmentInComparison.Counter.lists")
  static List<String> clearListsAndGet(List<String> l) {
    Counter.lists.clear();
    return l;
  }

  // The call in the right operand side-effects a static field of a mutable type.  The call might
  // modify the object that the field holds, which might be the list that `a` denotes.  If it is,
  // then the comparison is true and `b` is empty.
  void sideEffectsOnlyMutableStaticField(@NonEmpty List<String> a) {
    List<String> b;
    if (a == (b = clearListsAndGet(a))) {
      // :: error: [assignment]
      @NonEmpty List<String> m = b;
    }
  }
}
