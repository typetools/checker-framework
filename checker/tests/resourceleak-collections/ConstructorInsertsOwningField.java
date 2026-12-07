// A constructor that inserts an owning field into an owning collection field still has to dispose
// of the resource if it throws afterward.

import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.calledmethods.qual.EnsuresCalledMethods;
import org.checkerframework.checker.collectionownership.qual.*;
import org.checkerframework.checker.mustcall.qual.*;

@InheritableMustCall("close")
class ConstructorInsertsOwningField {
  final @Owning Resource resource;
  final @OwningCollection List<Resource> resources = new ArrayList<>();

  ConstructorInsertsOwningField() throws Exception {
    // :: error: required.method.not.called
    Resource r = new Resource();
    this.resource = r;
    this.resources.add(this.resource);
    mayThrow();
  }

  static void mayThrow() throws Exception {}

  @EnsuresCalledMethods(
      value = "this.resource",
      methods = {"close", "flush"})
  @CollectionFieldDestructor("resources")
  public void close() {
    resource.close();
    resource.flush();
    for (Resource x : resources) {
      x.close();
      x.flush();
    }
  }
}
