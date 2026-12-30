// If a constructor inserts an element into an owning collection field of the object being
// constructed and then throws an exception, then the caller cannot dispose of the element.  This is
// true whether the constructor accesses the field through `this` or through `super`.

import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.collectionownership.qual.*;

class ConstructorInsertSuperField {

  static class Base implements Closeable {
    final List<Resource> items = new ArrayList<>();

    @Override
    @CollectionFieldDestructor("items")
    public void close() {
      for (Resource r : items) {
        r.close();
        r.flush();
      }
    }
  }

  static class InsertThroughThis extends Base {
    InsertThroughThis() throws IOException {
      // :: error: required.method.not.called
      this.items.add(new Resource());
      throw new IOException();
    }
  }

  static class InsertThroughSuper extends Base {
    InsertThroughSuper() throws IOException {
      // :: error: required.method.not.called
      super.items.add(new Resource());
      throw new IOException();
    }
  }

  static class InsertThroughSuperNormalReturn extends Base {
    InsertThroughSuperNormalReturn() {
      super.items.add(new Resource());
    }
  }
}
