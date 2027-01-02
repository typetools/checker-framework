import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.TerminatesExecution;

// A switch without a `case null` label throws NullPointerException if its selector is null, so the
// selector is non-null after the switch.
public class SwitchSelectorNonNull {

  enum Color {
    RED,
    GREEN;

    @Nullable Color next;
  }

  @NonNull String string(@Nullable String s) {
    // :: error: [switching.nullable]
    switch (s) {
      default:
        break;
    }
    return s;
  }

  @NonNull String stringCase(@Nullable String s) {
    // :: error: [switching.nullable]
    switch (s) {
      case "a":
        return s;
      default:
        return s;
    }
  }

  @NonNull Color enumSelector(@Nullable Color c) {
    // :: error: [switching.nullable]
    switch (c) {
      case RED:
        break;
      default:
        break;
    }
    return c;
  }

  @NonNull Integer boxed(@Nullable Integer i) {
    // :: error: [switching.nullable]
    switch (i) {
      default:
        break;
    }
    return i;
  }

  // The Nullness Checker refines both sides of an assignment that is a switch selector, and the
  // operand of a reference cast that is a switch selector.  It refines neither the sides of an
  // assignment to a boxed primitive nor the operand of a cast to a boxed primitive, because the
  // switch unboxes such a selector.

  @NonNull Integer boxedAssignment(@Nullable Integer i, @Nullable Integer j) {
    // :: error: [switching.nullable]
    switch (i = j) {
      default:
        break;
    }
    // :: error: [dereference.of.nullable]
    i.toString();
    // :: error: [return]
    return j;
  }

  @NonNull Object boxedCast(@Nullable Object o) {
    // :: error: [switching.nullable]
    switch ((Integer) o) {
      default:
        break;
    }
    // :: error: [return]
    return o;
  }

  @NonNull String assignment(@Nullable String s, @Nullable String t) {
    // :: error: [switching.nullable]
    switch (s = t) {
      default:
        break;
    }
    t.toString();
    return s;
  }

  @NonNull Color enumAssignment(@Nullable Color c, @Nullable Color d) {
    // :: error: [switching.nullable]
    switch (c = d) {
      case RED:
        c.toString();
        d.toString();
        break;
      default:
        c.toString();
        d.toString();
        break;
    }
    return c;
  }

  @NonNull String nestedAssignment(@Nullable String s, @Nullable String t, @Nullable String u) {
    // :: error: [switching.nullable]
    switch (s = t = u) {
      default:
        break;
    }
    s.toString();
    t.toString();
    return u;
  }

  // After the assignment to `c`, `c.next` is a field of a different object than the one whose field
  // the switch tests, so the null check of the selector does not refine `c.next`.
  @NonNull Color selectorReassignsReceiver(Color color) {
    @Nullable Color c = color;
    // :: error: [switching.nullable]
    switch (c = c.next) {
      default:
        break;
    }
    // :: error: [dereference.of.nullable]
    c.next.toString();
    return c;
  }

  @NonNull Color selectorDoesNotReassignReceiver(Color c, @Nullable Color d) {
    // :: error: [switching.nullable]
    switch (d = c.next) {
      default:
        break;
    }
    c.next.toString();
    return d;
  }

  @NonNull Object cast(@Nullable Object o) {
    // :: error: [switching.nullable]
    switch ((String) o) {
      default:
        break;
    }
    return o;
  }

  @NonNull Object nullableCast(@Nullable String s) {
    // :: error: [switching.nullable]
    switch ((@Nullable String) s) {
      default:
        break;
    }
    return s;
  }

  @NonNull Object assignmentOfCast(@Nullable String s, @Nullable Object o) {
    // :: error: [switching.nullable]
    switch (s = (String) o) {
      default:
        break;
    }
    s.toString();
    return o;
  }

  @NonNull Object castOfAssignment(@Nullable Object s, @Nullable Object t) {
    // :: error: [switching.nullable]
    switch ((String) (s = t)) {
      default:
        break;
    }
    s.toString();
    return t;
  }

  @NonNull Object assignmentOfCastOfAssignment(
      @Nullable String s, @Nullable Object u, @Nullable Object t) {
    // :: error: [switching.nullable]
    switch (s = (String) (u = t)) {
      default:
        break;
    }
    s.toString();
    u.toString();
    return t;
  }

  void concatenation(@Nullable String s) {
    switch ("a" + s) {
      default:
        break;
    }
  }

  // The NullPointerException is an exceptional exit from the switch, so the selector may be null in
  // the handler.
  void caught(@Nullable String s) {
    try {
      // :: error: [switching.nullable]
      switch (s) {
        default:
          break;
      }
    } catch (NullPointerException e) {
      // :: error: [dereference.of.nullable]
      s.length();
    }
  }

  @TerminatesExecution
  static String stop() {
    throw new Error();
  }

  // The concatenation is unreachable, so it has no abstract value, and so the conditional
  // expression has none either.  The null check of the selector has no value to refine.
  void unreachableOperandInSelector(boolean b, @Nullable String s) {
    // :: error: [switching.nullable]
    switch (b ? stop() + "" : s) {
      default:
        break;
    }
  }
}
