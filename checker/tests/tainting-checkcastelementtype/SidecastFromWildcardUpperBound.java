import org.checkerframework.checker.tainting.qual.Tainted;
import org.checkerframework.checker.tainting.qual.Untainted;

// Sidecasts to a non-generic type from a type whose type argument is a wildcard.
public class SidecastFromWildcardUpperBound {

  interface A<T> extends Iterable<T> {}

  interface FixedUntainted extends Iterable<@Untainted String> {}

  interface FixedTainted extends Iterable<@Tainted String> {}

  // Javac verifies that the Iterable type argument is String.  `@Untainted String` has no proper
  // subtype, so the Iterable type argument of the value of `a` is `@Untainted String`.
  void fromBottomUpperBound(A<? extends @Untainted String> a) {
    FixedUntainted u = (FixedUntainted) a;
    // :: warning: [cast.unsafe]
    FixedTainted t = (FixedTainted) a;
  }

  // The value of `a` can be an `A<@Untainted String>` or an `A<@Tainted String>`, and Iterable is
  // invariant, so neither cast is safe.
  void fromTopUpperBound(A<? extends @Tainted String> a) {
    // :: warning: [cast.unsafe]
    FixedUntainted u = (FixedUntainted) a;
    // :: warning: [cast.unsafe]
    FixedTainted t = (FixedTainted) a;
  }
}
