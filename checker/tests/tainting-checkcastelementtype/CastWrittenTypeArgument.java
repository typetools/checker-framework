// Downcasts to a generic class whose declaration nests its type parameter within a type argument of
// its supertype.  The run-time check of the cast does not verify the type argument that is written
// in the cast, so the expression type must determine it.

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.checkerframework.checker.tainting.qual.Untainted;

public class CastWrittenTypeArgument {

  static class ListOfList<T> extends ArrayList<List<T>> {}

  static class ListOfListOfList<T> extends ArrayList<List<List<T>>> {}

  static class ListMap<K, V> extends HashMap<K, List<V>> {}

  void unboundedWildcard(Collection<?> c) {
    // :: warning: [cast.unsafe]
    Object o1 = (ListOfList<? extends @Untainted Object>) c;
    Object o2 = (ListOfList<?>) c;
  }

  void deeplyNested(Collection<? extends List<?>> c) {
    // :: warning: [cast.unsafe]
    Object o1 = (ListOfListOfList<? extends @Untainted Object>) c;
    Object o2 = (ListOfListOfList<?>) c;
  }

  // The expression type determines the type argument for K, but not the one for V.
  void twoTypeParameters(Map<? extends @Untainted Object, ?> m) {
    // :: warning: [cast.unsafe]
    Object o1 = (ListMap<? extends @Untainted Object, ? extends @Untainted Object>) m;
    Object o2 = (ListMap<? extends @Untainted Object, ?>) m;
  }
}
