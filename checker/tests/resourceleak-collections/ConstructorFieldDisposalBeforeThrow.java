// A constructor that assigns an owning collection to a field and then throws an exception still
// owns the collection's elements on that exceptional path.  A disposal loop over the field
// disposes of them.

import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;

class ConstructorFieldDisposalBeforeThrow implements Closeable {
  List<Resource> items;

  ConstructorFieldDisposalBeforeThrow(boolean fail) throws IOException {
    List<Resource> list = new ArrayList<>();
    list.add(new Resource());
    items = list;
    if (fail) {
      for (Resource r : items) {
        r.close();
        r.flush();
      }
      throw new IOException();
    }
  }

  ConstructorFieldDisposalBeforeThrow(int unused) throws IOException {
    List<Resource> list = new ArrayList<>();
    // :: error: unfulfilled.collection.obligations
    list.add(new Resource());
    items = list;
    throw new IOException();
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
