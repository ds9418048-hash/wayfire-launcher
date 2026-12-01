import ru.wayfire.engine.Json;
import ru.wayfire.engine.LaunchCommand;

import java.util.*;

/** Самопроверка: javac -d out src/ru/wayfire/engine/*.java test/EngineTest.java && java -cp out EngineTest */
public class EngineTest {
    @SuppressWarnings("unchecked")
    public static void main(String[] a) {
        String json = "{\"mainClass\":\"net.minecraft.client.main.Main\",\"arguments\":{"
            + "\"jvm\":[{\"rules\":[{\"action\":\"allow\",\"os\":{\"name\":\"osx\"}}],\"value\":\"-XstartOnFirstThread\"},"
            + "{\"rules\":[{\"action\":\"allow\",\"os\":{\"name\":\"linux\"}}],\"value\":[\"-Dlinux=1\",\"-Dn=${natives_directory}\"]},"
            + "\"-Djava.library.path=${natives_directory}\",\"-cp\",\"${classpath}\"],"
            + "\"game\":[\"--username\",\"${auth_player_name}\",{\"rules\":[{\"action\":\"allow\",\"features\":{\"has_custom_resolution\":true}}],\"value\":[\"--width\",\"${resolution_width}\"]},"
            + "{\"rules\":[{\"action\":\"allow\",\"features\":{\"is_demo_user\":true}}],\"value\":\"--demo\"},\"--note\",\"a\\u0042${нет}\"]}}";
        Map<String, Object> v = (Map<String, Object>) Json.parse(json);
        Map<String, String> vars = new HashMap<>();
        vars.put("natives_directory", "/n"); vars.put("classpath", "/a.jar:/b.jar"); vars.put("auth_player_name", "Ember_1234"); vars.put("resolution_width", "1280");
        List<String> r = LaunchCommand.build(v, vars, new HashSet<>(Arrays.asList("has_custom_resolution")), 4);
        List<String> want = Arrays.asList("-Xmx4G", "-Xms512M", "-Dlinux=1", "-Dn=/n", "-Djava.library.path=/n", "-cp", "/a.jar:/b.jar",
            "net.minecraft.client.main.Main", "--username", "Ember_1234", "--width", "1280", "--note", "aB${нет}");
        if (!r.equals(want)) throw new AssertionError("ждали " + want + ", получили " + r);
        System.out.println("EngineTest: всё проверено");
    }
}
