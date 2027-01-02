import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.Pure;

// An assignment discards the refinement of an expression if the expression might read the location
// that is assigned.
public class AssignmentChangesLocations {

  static class C {
    @Nullable Object f;
    Object o = "";
  }

  // Assigning `a[i]` changes `a[i][0]`, because `a[i][0]` reads `a[i]`.
  static void elementOfReassignedArray(@Nullable String[][] a, int i) {
    if (a[i][0] != null) {
      a[i] = new @Nullable String[1];
      // :: error: [dereference.of.nullable]
      a[i][0].length();
    }
  }

  // Assigning `cs[0]` changes `cs[0].f`, because `cs[0].f` reads `cs[0]`.
  static void fieldOfReassignedElement(C[] cs, C fresh) {
    if (cs[0].f != null) {
      cs[0] = fresh;
      // :: error: [dereference.of.nullable]
      cs[0].f.toString();
    }
  }

  // Assigning `cs[i]` changes `cs[0].f` if `i` is 0.
  static void fieldOfPossiblyReassignedElement(C[] cs, C fresh, int i) {
    if (cs[0].f != null) {
      cs[i] = fresh;
      // :: error: [dereference.of.nullable]
      cs[0].f.toString();
    }
  }

  static class D {
    @Nullable D f;
    @Nullable Object g;
  }

  // Assigning `y.f` changes `x.f.g` if `x` and `y` are the same object, because `x.f.g` reads
  // `x.f`.
  static void fieldOfReassignedField(D x, D y) {
    if (x.f != null && x.f.g != null) {
      y.f = new D();
      // :: error: [dereference.of.nullable]
      x.f.g.toString();
    }
  }

  static class Holder {
    @Nullable Holder next;
    int count;

    @Pure
    int index() {
      return next == null ? 0 : 1;
    }

    @Pure
    int countIndex() {
      return count;
    }
  }

  // Assigning `h.next` might change `h.index()`, and therefore `a[h.index()]`, because the method's
  // result might depend on `h.next`.
  static void arrayIndexedByMethodCall(@Nullable String[] a, Holder h) {
    if (a[h.index()] != null) {
      h.next = null;
      // :: error: [dereference.of.nullable]
      a[h.index()].length();
    }
  }

  // Assigning `h.count` might change `h.countIndex()`, even though the type of `h.count` is
  // unrelated to the type of `h`.
  static void arrayIndexedByMethodCallPrimitiveField(@Nullable String[] a, Holder h) {
    if (a[h.countIndex()] != null) {
      h.count = 1;
      // :: error: [dereference.of.nullable]
      a[h.countIndex()].length();
    }
  }

  // Assigning `counts[0]` does not change `s.length()`, because a string is immutable.
  static void arrayIndexedByStringLength(@Nullable String[] a, int[] counts, String s) {
    if (a[s.length() - 1] != null) {
      counts[0] = 1;
      a[s.length() - 1].toString();
    }
  }

  // `s.length()` is a call of `String.length()`, even though the type of `s` is a type variable.
  static <T extends String> void arrayIndexedByStringLengthTypeVariable(
      @Nullable String[] a, int[] counts, T s) {
    if (a[s.length() - 1] != null) {
      counts[0] = 1;
      a[s.length() - 1].toString();
    }
  }

  // Assigning `flags[0]` does not change `s.charAt(i)`, because a string is immutable.
  static void arrayIndexedByCharAt(@Nullable Object[] a, boolean[] flags, String s, int i) {
    if (a[s.charAt(i) - 'a'] != null) {
      flags[0] = true;
      a[s.charAt(i) - 'a'].toString();
    }
  }

  // Assigning `flags[0]` does not change `s.indexOf(t)`, because a string is immutable.
  static void arrayIndexedByIndexOf(@Nullable Object[] a, boolean[] flags, String s, String t) {
    if (a[s.indexOf(t)] != null) {
      flags[0] = true;
      a[s.indexOf(t)].toString();
    }
  }

  // Assigning `flags[0]` does not change `Math.min(i, j)`, which reads only its arguments.
  static void arrayIndexedByMathMin(@Nullable Object[] a, boolean[] flags, int i, int j) {
    if (a[Math.min(i, j)] != null) {
      flags[0] = true;
      a[Math.min(i, j)].toString();
    }
  }

  // Assigning `flags[0]` does not change `Character.getNumericValue(c)`, which reads only its
  // argument.
  static void arrayIndexedByGetNumericValue(@Nullable Object[] a, boolean[] flags, char c) {
    if (a[Character.getNumericValue(c)] != null) {
      flags[0] = true;
      a[Character.getNumericValue(c)].toString();
    }
  }

  // Assigning `h.count` changes `Math.min(h.count, i)`, because the call's argument reads
  // `h.count`.
  static void arrayIndexedByMathMinOfReassignedField(@Nullable Object[] a, Holder h, int i) {
    if (a[Math.min(h.count, i)] != null) {
      h.count = 1;
      // :: error: [dereference.of.nullable]
      a[Math.min(h.count, i)].toString();
    }
  }

  // Assigning `chars[0]` changes `Character.codePointAt(chars, 0)`, because the method reads an
  // element of its argument.
  static void arrayIndexedByCodePointAt(@Nullable Integer[] a, char[] chars) {
    if (a[Character.codePointAt(chars, 0)] != null) {
      chars[0] = 'x';
      // :: error: [dereference.of.nullable]
      a[Character.codePointAt(chars, 0)].toString();
    }
  }

  // Assigning `h.count` does not change `s.indexOf(t)`, because a string is immutable.
  static void arrayIndexedByIndexOfFieldAssignment(
      @Nullable Object[] a, Holder h, String s, String t) {
    if (a[s.indexOf(t)] != null) {
      h.count = 1;
      a[s.indexOf(t)].toString();
    }
  }

  static class Digits {
    int[] elements = {0};
    @Nullable Object f;

    @Pure
    @Override
    public String toString() {
      return f == null || elements[0] == 0 ? "0" : "1";
    }
  }

  // Assigning `d.elements[0]` might change `"" + d`, because the concatenation calls
  // `d.toString()`.
  static void arrayIndexedByConcatenationArgument(@Nullable Object[] a, Digits d) {
    if (a[Integer.parseInt("" + d)] != null) {
      d.elements[0] = 1;
      // :: error: [dereference.of.nullable]
      a[Integer.parseInt("" + d)].toString();
    }
  }

  // Assigning `d.elements[0]` might change `"" + d`, because the concatenation calls
  // `d.toString()`.
  static void arrayIndexedByConcatenationReceiver(@Nullable Object[] a, Digits d) {
    if (a[("" + d).length()] != null) {
      d.elements[0] = 1;
      // :: error: [dereference.of.nullable]
      a[("" + d).length()].toString();
    }
  }

  // Assigning `d.f` might change `"" + d`, because the concatenation calls `d.toString()`.
  static void arrayIndexedByConcatenationFieldAssignment(@Nullable Object[] a, Digits d) {
    if (a[Integer.parseInt("" + d)] != null) {
      d.f = null;
      // :: error: [dereference.of.nullable]
      a[Integer.parseInt("" + d)].toString();
    }
  }

  // The assignment might change `"" + d`, and therefore which element of `ds` the second statement
  // reads, because the concatenation calls `d.toString()`.
  static void assignedFieldIndexedByConcatenation(Digits[] ds, Digits d) {
    ds[Integer.parseInt("" + d)].f = "";
    // :: error: [dereference.of.nullable]
    ds[Integer.parseInt("" + d)].f.toString();
  }

  // The assignment does not change `s.charAt(i)`, and therefore both statements access the same
  // element of `ds`, because a string is immutable.
  static void assignedFieldIndexedByCharAt(Digits[] ds, String s, int i) {
    ds[s.charAt(i)].f = "";
    ds[s.charAt(i)].f.toString();
  }

  // Assigning `flags[0]` does not change `s + i`, because the concatenation does not call a
  // `toString()` method that reads an assignable location.
  static void arrayIndexedByConcatenationOfImmutables(
      @Nullable Object[] a, boolean[] flags, String s, int i) {
    if (a[Integer.parseInt(s + i)] != null) {
      flags[0] = true;
      a[Integer.parseInt(s + i)].toString();
    }
  }

  static class Named {
    String name = "";
  }

  // Assigning `n2.name` might change `n1.name`, and therefore `n1.name.length()`.
  static void arrayIndexedByLengthOfReassignedField(@Nullable String[] a, Named n1, Named n2) {
    if (a[n1.name.length()] != null) {
      n2.name = "x";
      // :: error: [dereference.of.nullable]
      a[n1.name.length()].toString();
    }
  }

  // Assigning `names[0]` might change `names[i]`, and therefore `names[i].length()`.
  // `a` and `names` cannot be the same array, so the assignment does not change an element of `a`.
  static void arrayIndexedByLengthOfReassignedElement(
      @Nullable Integer[] a, String[] names, int i) {
    if (a[names[i].length()] != null) {
      names[0] = "x";
      // :: error: [dereference.of.nullable]
      a[names[i].length()].toString();
    }
  }

  // The values of `x` and `y` might be the same object, even though neither type is a subtype of
  // the other.
  static <T extends D, U extends D> void typeVariableReceivers(T x, U y) {
    if (x.f != null) {
      y.f = null;
      // :: error: [dereference.of.nullable]
      x.f.toString();
    }
  }

  static class Box<T> {
    @Nullable Object g;
  }

  // The values of `x` and `y` might be the same object, even though neither type is a subtype of
  // the other.
  static void wildcardReceivers(Box<? extends Number> x, Box<? super Integer> y) {
    if (x.g != null) {
      y.g = null;
      // :: error: [dereference.of.nullable]
      x.g.toString();
    }
  }

  static class E {
    E next;
    @Nullable Object g;

    E(E next) {
      this.next = next;
    }

    @Pure
    E getNext() {
      return next;
    }
  }

  @Pure
  static E getNextStatic(E e) {
    return e.next;
  }

  // A method can read any field, not only the fields of its receiver and arguments.
  static void methodCallReceiver(E x, E fresh) {
    if (x.getNext().g != null) {
      x.next = fresh;
      // :: error: [dereference.of.nullable]
      x.getNext().g.toString();
    }
  }

  static void methodCallArgument(E x, E fresh) {
    if (getNextStatic(x).g != null) {
      x.next = fresh;
      // :: error: [dereference.of.nullable]
      getNextStatic(x).g.toString();
    }
  }

  @Pure
  static E first(E[] es) {
    return es[0];
  }

  // A method can read any array element, not only the elements of arrays in its receiver and
  // arguments.
  static void methodCallReadsArrayElement(E[] es, E fresh) {
    if (first(es).g != null) {
      es[0] = fresh;
      // :: error: [dereference.of.nullable]
      first(es).g.toString();
    }
  }

  static class S {
    static @Nullable Object sf;
  }

  static class S1 extends S {}

  static class S2 extends S {}

  // `S1.sf` and `S2.sf` are the same location, even though neither class is a subclass of the
  // other.
  static void staticFieldThroughSubclasses() {
    if (S1.sf != null) {
      S2.sf = null;
      // :: error: [dereference.of.nullable]
      S1.sf.toString();
    }
  }

  static class ElemC {}

  static class ElemD extends ElemC implements java.io.Serializable {}

  // One `ElemD[]` can be both `xs` and `ys`, though neither `ElemC[]` nor `Serializable[]` is a
  // subtype of the other.
  static void arraysWithInterfaceElementType(
      @Nullable ElemC[] xs, java.io.@Nullable Serializable[] ys) {
    if (xs[0] != null) {
      ys[0] = null;
      // :: error: [dereference.of.nullable]
      xs[0].toString();
    }
  }

  interface I {}

  interface J {}

  // One array of a class that implements both `I` and `J` can be both `is` and `js`.
  static void arraysWithUnrelatedInterfaceElementTypes(@Nullable I[] is, @Nullable J[] js) {
    if (js[0] != null) {
      is[0] = null;
      // :: error: [dereference.of.nullable]
      js[0].toString();
    }
  }

  // No array is both an `Integer[]` and a `String[]`.
  static void arraysWithUnrelatedClassElementTypes(@Nullable Integer[] xs, @Nullable String[] ys) {
    if (xs[0] != null) {
      ys[0] = null;
      xs[0].toString();
    }
  }
}
