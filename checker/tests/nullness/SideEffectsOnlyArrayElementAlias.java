import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectsOnly;

// A call that side-effects an array element might change the value of any array access that might
// denote the same element.
public class SideEffectsOnlyArrayElementAlias {

  @SideEffectsOnly("#1[0]")
  static void clearFirst(@Nullable String[] array) {
    array[0] = null;
  }

  @SideEffectsOnly("#1[#2]")
  static void clearAt(@Nullable String[] array, int index) {
    array[index] = null;
  }

  // `i` might be 0.
  void unknownIndex(@Nullable String[] a, int i) {
    if (a[i] != null) {
      clearFirst(a);
      // :: error: (dereference.of.nullable)
      a[i].toString();
    }
  }

  // `i` might be 1.
  void unknownSideEffectedIndex(@Nullable String[] a, int i) {
    if (a[1] != null) {
      clearAt(a, i);
      // :: error: (dereference.of.nullable)
      a[1].toString();
    }
  }

  // `a` might be `b`.
  void aliasedArray(@Nullable String[] a, @Nullable String[] b) {
    if (a[0] != null) {
      clearFirst(b);
      // :: error: (dereference.of.nullable)
      a[0].toString();
    }
  }

  void differentIndex(@Nullable String[] a, @Nullable String[] b) {
    if (a[1] != null) {
      clearFirst(a);
      a[1].toString();
      clearFirst(b);
      a[1].toString();
    }
  }

  // No object is both a String[] and an Integer[].
  void unrelatedArray(@Nullable Integer[] a, @Nullable String[] b, int i) {
    if (a[i] != null) {
      clearFirst(b);
      a[i].toString();
    }
  }

  // A fresh array is not `a`.
  void freshArray(@Nullable String[] a) {
    if (a[0] != null) {
      clearFirst(new @Nullable String[1]);
      a[0].toString();
      clearFirst(new @Nullable String[] {a[0]});
      a[0].toString();
    }
  }

  @SideEffectsOnly("#1[0]")
  static void clearFirstOfFirstRow(@Nullable String[][] rows) {
    rows[0][0] = null;
  }

  @SideEffectsOnly("#1[0][0]")
  static void clearFirstElementOfFirstRow(@Nullable String[][] rows) {
    rows[0][0] = null;
  }

  // The fresh array holds `b`, which might be `a`.
  void arrayInFreshArray(@Nullable String[] a, @Nullable String[] b) {
    if (a[0] != null) {
      clearFirstOfFirstRow(new @Nullable String[][] {b});
      // :: error: (dereference.of.nullable)
      a[0].toString();
    }
    if (a[0] != null) {
      clearFirstElementOfFirstRow(new @Nullable String[][] {b});
      // :: error: (dereference.of.nullable)
      a[0].toString();
    }
  }
}
