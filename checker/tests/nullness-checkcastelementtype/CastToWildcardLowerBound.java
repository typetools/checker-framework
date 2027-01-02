// Downcasts to a type with a wildcard type argument.  By default, the lower bound of a type
// parameter, and of a wildcard that corresponds to the type parameter, is @UnknownKeyFor.  But, in
// java.* packages, the default is @KeyForBottom.  A wildcard that is no more restrictive than its
// type parameter states nothing about the value, so the difference does not make a cast unsafe.

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.checkerframework.checker.nullness.qual.KeyForBottom;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.UnknownKeyFor;

public class CastToWildcardLowerBound {

  static class MyList<T> extends ArrayList<T> {}

  static class ListOfList<T> extends ArrayList<List<T>> {}

  static class BottomList<@KeyForBottom T> extends ArrayList<T> {}

  void unbounded(Collection<?> c) {
    MyList<?> l1 = (MyList<?>) c;
    BottomList<?> l2 = (BottomList<?>) c;
  }

  void array(Collection<?>[] c) {
    MyList<?>[] l = (MyList<?>[]) c;
  }

  void nonNull(Collection<? extends @NonNull Object> c) {
    MyList<? extends @NonNull Object> l1 = (MyList<? extends @NonNull Object>) c;
    MyList<?> l2 = (MyList<?>) c;
  }

  void nullable(Collection<? extends @Nullable Object> c) {
    // :: warning: [cast.unsafe]
    MyList<? extends @NonNull Object> l = (MyList<? extends @NonNull Object>) c;
  }

  void nested(Collection<? extends List<?>> c) {
    ListOfList<?> l = (ListOfList<?>) c;
  }

  // The explicit lower bound of the wildcard excludes type arguments that the type parameter
  // permits.
  void explicitLowerBound(
      Collection<? super @KeyForBottom String> bottom,
      Collection<? super @UnknownKeyFor String> unknown) {
    BottomList<? super @UnknownKeyFor String> l1 =
        // :: warning: [cast.unsafe]
        (BottomList<? super @UnknownKeyFor String>) bottom;
    BottomList<? super @UnknownKeyFor String> l2 =
        (BottomList<? super @UnknownKeyFor String>) unknown;
  }
}
