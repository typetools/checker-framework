// Test for passing a resource collection to JDK methods that accept one.

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;

class JdkCollectionParameters {

  void jdkMethods(@OwningCollection List<Resource> resources, List<Resource> others) {
    Collections.reverse(resources);
    Collections.shuffle(resources);
    others.containsAll(resources);
    List<Resource> unused = new ArrayList<>();
    unused.removeAll(resources);
    // Collections.fill discards the elements, so the list must have no obligation.
    // :: error: argument
    Collections.fill(resources, null);
    for (Resource r : resources) {
      r.close();
      r.flush();
    }
    Collections.fill(resources, null);
  }
}
