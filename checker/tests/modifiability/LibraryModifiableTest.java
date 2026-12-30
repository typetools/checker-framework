// Test the Modifiability Checker's annotations for `Properties` and `ElementFilter` in the
// annotated JDK.

import java.util.Iterator;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.ModuleElement;
import javax.lang.model.element.RecordComponentElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.util.ElementFilter;
import org.checkerframework.checker.modifiability.qual.Modifiable;
import org.checkerframework.checker.modifiability.qual.Shrinkable;

public class LibraryModifiableTest {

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
    @Modifiable Set<RecordComponentElement> components = ElementFilter.recordComponentsIn(elementSet);
    components.clear();
    @Modifiable List<ModuleElement> modules = ElementFilter.modulesIn(elementList);
    modules.remove(0);
  }

  void elementFilterDirectives(List<? extends ModuleElement.Directive> directives) {
    @Modifiable List<ModuleElement.ExportsDirective> exports = ElementFilter.exportsIn(directives);
    exports.remove(0);
    @Modifiable List<ModuleElement.UsesDirective> uses = ElementFilter.usesIn(directives);
    uses.remove(0);
  }

  void elementFilterIterator(
      List<? extends Element> elementList, Set<? extends Element> elementSet) {
    List<ExecutableElement> methods = ElementFilter.methodsIn(elementList);
    @Shrinkable Iterator<ExecutableElement> methodsIterator = methods.iterator();
    methodsIterator.remove();
    Set<VariableElement> fields = ElementFilter.fieldsIn(elementSet);
    @Shrinkable Iterator<VariableElement> fieldsIterator = fields.iterator();
    fieldsIterator.remove();
  }
}
