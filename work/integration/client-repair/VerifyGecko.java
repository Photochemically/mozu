import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import software.bernie.geckolib.core.molang.MolangException;
import software.bernie.geckolib.loading.json.typeadapter.BakedAnimationsAdapter;
import software.bernie.geckolib.loading.object.BakedAnimations;
import software.bernie.geckolib.util.JsonUtil;

// Offline comparison. Use the private per-animation method for the negative
// control because the public adapter catches errors and omits broken clips.
class VerifyGecko {
    public static void main(String[] args) throws Exception {
        var bake = BakedAnimationsAdapter.class.getDeclaredMethod("bakeAnimation",
                String.class, JsonObject.class, JsonDeserializationContext.class);
        bake.setAccessible(true);
        var adapter = new BakedAnimationsAdapter();
        var context = new JsonDeserializationContext() {
            public <T> T deserialize(JsonElement value, Type type) {
                return JsonUtil.GEO_GSON.fromJson(value, type);
            }
        };
        var input = new InputStreamReader(System.in, StandardCharsets.UTF_8);
        for (var entry : JsonParser.parseReader(input).getAsJsonArray()) {
            var sample = entry.getAsJsonObject();
            String name = sample.get("name").getAsString();
            String clip = sample.get("clip").getAsString();
            var before = sample.getAsJsonObject("before");
            var after = sample.getAsJsonObject("after");
            try {
                bake.invoke(adapter, clip, before.getAsJsonObject(clip), context);
                throw new AssertionError("Unexpected valid original: " + name);
            } catch (InvocationTargetException error) {
                if (!(error.getCause() instanceof MolangException)) throw error;
            }
            var baked = JsonUtil.GEO_GSON.fromJson(after, BakedAnimations.class);
            if (!baked.animations().keySet().equals(before.keySet()))
                throw new AssertionError("Incomplete animations: " + name);
            System.out.println(name + " " + clip + " MolangException -> " + baked.animations().size());
        }
    }
}
