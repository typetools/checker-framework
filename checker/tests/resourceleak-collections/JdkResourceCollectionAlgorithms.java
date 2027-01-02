// JDK sorting and searching borrow resource collections; callbacks may consume resources.

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

class JdkResourceCollectionAlgorithms {

  void borrowed(
      List<Resource> resources,
      Resource key,
      Comparator<Resource> comparator,
      Predicate<Resource> predicate) {
    Collections.sort(resources, comparator);
    Collections.binarySearch(resources, key, comparator);
    resources.sort(Comparator.comparingInt(resource -> resource.hashCode()));
    predicate.test(key);
  }

  void leakSorted() {
    List<Resource> resources = new ArrayList<>();
    // :: error: unfulfilled.collection.obligations
    resources.add(new Resource());
    Collections.sort(resources, Comparator.comparingInt(resource -> resource.hashCode()));
  }
}
