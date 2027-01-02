import org.checkerframework.checker.nullness.qual.Nullable;

// In `(a.next = b.next) != null`, `b.next` holds the tested value after the assignment, whether or
// not `a` and `b` are the same object.
public class FieldCopyComparedToNull {

  static class Link {
    @Nullable Link next;
  }

  void copy(Link a, Link b) {
    if ((a.next = b.next) != null) {
      a.next.toString();
      b.next.toString();
    }
  }

  void nestedCopy(Link a, Link b, Link c) {
    if ((a.next = (c.next = b.next)) != null) {
      a.next.toString();
      b.next.toString();
      c.next.toString();
    }
  }

  void copyComparedToNonNull(Link a, Link b, Link nonNull) {
    if ((a.next = b.next) == nonNull) {
      a.next.toString();
      b.next.toString();
    }
  }

  void receiverIsReassigned(Link a, Link link) {
    @Nullable Link b = link;
    if ((b = (a.next = b.next)) != null) {
      b.toString();
      // :: error: [dereference.of.nullable]
      b.next.toString();
    }
  }

  // If `a` and `b` are the same object, the assignment changes which object `b.next` is.
  void receiverMightBeReassigned(Link a, Link b) {
    if (b.next != null && (a.next = b.next.next) != null) {
      if (b.next != null) {
        // :: error: [dereference.of.nullable]
        b.next.next.toString();
      }
    }
  }
}
