// Non-resource empty collections and wildcard function results keep their default bounds.

import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

class JdkCollectionNonResourceBounds {

  void results(Supplier<?> supplier, Function<?, ?> function) {
    Object supplied = supplier.get();
    Object applied = function.apply(null);
  }

  void emptyCollections() {
    List<String> strings = Collections.emptyList();
    List<?> values = Collections.emptyList();
    Iterator<?> iterator = Collections.emptyIterator();
  }
}
