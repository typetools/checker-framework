// In a constructor, an owning collection field of the object being constructed defaults to
// @OwningCollectionWithoutObligation.  Tests that the default does not apply to a use of the field
// in a lambda in the constructor, nor to a field of an outer class in a constructor of an inner
// class.

import java.io.Closeable;
import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;

class ConstructorFieldDefaultScope implements Closeable {
  List<Resource> items = new ArrayList<>();

  ConstructorFieldDefaultScope() {
    Runnable r =
        () -> {
          // :: error: method.invocation
          items.clear();
        };
  }

  class Inner {
    Inner() {
      // :: error: method.invocation
      items.clear();
    }
  }

  @Override
  @CollectionFieldDestructor("items")
  public void close() {
    for (Resource r : items) {
      r.close();
      r.flush();
    }
  }
}
