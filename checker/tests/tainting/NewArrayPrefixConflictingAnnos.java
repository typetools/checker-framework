// The validator checks the prefix of the element type of an array creation, as it does in a
// declaration.  In `new Sub<...>.Inner[0]`, where `Inner` is a member of `Super` and `Sub` extends
// `Super`, the enclosing type of `Inner` is `Super`, which lacks the type arguments of `Sub`.

import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

public class NewArrayPrefixConflictingAnnos {

  static class Super {
    class Inner {}
  }

  static class Sub<S> extends Super {}

  // :: error: (conflicting.annos)
  Object bad = new Sub<@Tainted @Untainted ?>.Inner[0];

  Object ok = new Sub<@Tainted ?>.Inner[0];

  // An array initializer that does not write a type.
  Super.Inner[] initializer = {};
}
