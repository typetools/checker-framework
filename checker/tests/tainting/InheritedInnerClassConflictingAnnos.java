// When an inner class is inherited, as `Inner` is in `Sub<...>.Inner`, the enclosing type of the
// inner class type is the superclass `Super`, which lacks the type arguments of `Sub`.  Validation
// still reports conflicting qualifiers on those type arguments.

import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

public class InheritedInnerClassConflictingAnnos {

  static class Super {
    class Inner {}
  }

  static class Sub<S> extends Super {}

  // :: error: (conflicting.annos)
  Sub<@Tainted @Untainted String> sub;

  // :: error: (conflicting.annos)
  Sub<@Tainted @Untainted String>.Inner inner;

  Sub<@Tainted String>.Inner okInner;
}
