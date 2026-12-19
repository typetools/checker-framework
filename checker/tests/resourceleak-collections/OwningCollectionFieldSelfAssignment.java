// Assigning an owning collection field to itself does not overwrite the collection.

import java.io.Closeable;
import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

class OwningCollectionFieldSelfAssignment implements Closeable {
  List<Resource> items = new ArrayList<>();

  @CreatesMustCallFor("this")
  void addThenSelfAssign(@Owning Resource r) {
    items.add(r);
    this.items = this.items;
  }

  @CreatesMustCallFor("this")
  void addThenOverwrite(@Owning Resource r) {
    items.add(r);
    // :: error: unfulfilled.collection.obligations
    this.items = new ArrayList<>();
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
