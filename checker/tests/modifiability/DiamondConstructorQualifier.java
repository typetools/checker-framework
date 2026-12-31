// Test the qualifier of a class instance creation that uses a diamond and is an argument of a
// generic method call, when the qualifier comes from the constructor's declaration.

import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.modifiability.qual.Growable;
import org.checkerframework.checker.modifiability.qual.Modifiable;

class DiamondConstructorQualifier {

  static class AliasList<E> extends ArrayList<E> {
    @SuppressWarnings({"inconsistent.constructor.type", "super.invocation"})
    @Modifiable AliasList() {}
  }

  static class CanonicalList<E> extends ArrayList<E> {
    @SuppressWarnings({"inconsistent.constructor.type", "super.invocation"})
    @Growable CanonicalList() {}
  }

  static <T> T id(T t) {
    return t;
  }

  // The annotated JDK, not the class file, contains the qualifier of the constructor.
  void annotatedJdkQualifier() {
    @Modifiable List<String> a = id(new ArrayList<String>());
    @Modifiable List<String> b = id(new ArrayList<>());
  }

  // `@Modifiable` is an alias for a qualifier in each hierarchy.
  void aliasQualifier() {
    @Growable List<String> a = id(new AliasList<String>());
    @Growable List<String> b = id(new AliasList<>());
  }

  void canonicalQualifier() {
    @Growable List<String> a = id(new CanonicalList<String>());
    @Growable List<String> b = id(new CanonicalList<>());
  }
}
