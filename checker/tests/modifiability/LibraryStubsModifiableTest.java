// Test the Modifiability Checker's stub-file annotations for JDK classes that the annotated JDK
// leaves unannotated, and for plume-util and hashmap-util.

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.util.ElementFilter;
import org.checkerframework.checker.modifiability.qual.IteratorPolyMod;
import org.checkerframework.checker.modifiability.qual.Modifiable;
import org.checkerframework.checker.modifiability.qual.Unmodifiable;
import org.plumelib.util.ArrayMap;
import org.plumelib.util.ArraySet;
import org.plumelib.util.CollectionsP;
import org.plumelib.util.IdentityArraySet;
import org.plumelib.util.MapsP;
import org.plumelib.util.WeakIdentityHashMap;

public class LibraryStubsModifiableTest {

  void properties(Properties defaults) {
    @Modifiable Properties p1 = new Properties();
    p1.setProperty("key", "value");
    @Modifiable Properties p2 = new Properties(10);
    p2.put("key", "value");
    @Modifiable Properties p3 = new Properties(defaults);
    p3.remove("key");
  }

  void elementFilter(List<? extends Element> elementList, Set<? extends Element> elementSet) {
    @Modifiable List<ExecutableElement> methods = ElementFilter.methodsIn(elementList);
    methods.remove(0);
    @Modifiable Set<VariableElement> fields = ElementFilter.fieldsIn(elementSet);
    fields.clear();
  }

  void plumeUtil(List<String> strings) {
    @Modifiable Map<String, String> m1 = new ArrayMap<>();
    m1.put("key", "value");
    @Modifiable Map<String, String> m2 = ArrayMap.newArrayMapOrHashMap(4);
    m2.put("key", "value");
    @Modifiable Set<String> s1 = new ArraySet<>(strings);
    s1.add("element");
    @Modifiable Set<String> s2 = ArraySet.newArraySetOrHashSet(4);
    s2.add("element");
    @Modifiable Set<String> s3 = new IdentityArraySet<>();
    s3.add("element");
    @Modifiable List<String> l1 = CollectionsP.concatenate(strings, strings);
    l1.add("element");
    @Modifiable Map<String, String> lru = MapsP.createLruCache(4);
    lru.put("key", "value");
    @Modifiable Map<String, String> weak = new WeakIdentityHashMap<>();
    weak.put("key", "value");
  }

  void withoutDuplicatesSorted(
      @Modifiable @IteratorPolyMod ArrayList<String> modifiable,
      @Unmodifiable List<String> unmodifiable) {
    @Modifiable List<String> l1 = CollectionsP.withoutDuplicatesSorted(modifiable);
    l1.add("element");
    // :: error: [assignment]
    @Modifiable List<String> l2 = CollectionsP.withoutDuplicatesSorted(unmodifiable);
    // The result might be a new ArrayList, so it might be modifiable.
    // :: error: [assignment]
    @Unmodifiable List<String> l3 = CollectionsP.withoutDuplicatesSorted(unmodifiable);
  }
}
