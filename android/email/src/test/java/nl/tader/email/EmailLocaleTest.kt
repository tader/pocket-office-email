package nl.tader.email

import android.app.AlertDialog
import android.os.Looper
import android.view.*
import android.widget.*
import nl.tader.toolkit.*
import org.json.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class EmailLocaleTest {
 private lateinit var activity:EpocActivity
 private lateinit var store:EmailStore
 private lateinit var workspace:EmailWorkspace
 private val scope="https://locale.invalid\nbinding\na"
 private class Offline:EmailTransport{var reads=0;var writes=0;override fun url()="https://locale.invalid";override fun configured()=true;override fun request(path:String,body:JSONObject?,success:(JSONObject)->Unit,failure:(String)->Unit){if(body==null)reads++else writes++;failure("fixture offline")}}
 private val transport=Offline()
 private fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
 private fun await(check:()->Boolean){val deadline=System.currentTimeMillis()+5000;while(System.currentTimeMillis()<deadline){Shadows.shadowOf(Looper.getMainLooper()).idle();if(check())return;Thread.yield()};assertTrue(check())}
 @Before fun setup(){activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();Ui.setLanguage(activity,"nl");activity.deleteDatabase("email.sqlite");store=EmailStore(activity);store.cache("https://locale.invalid","accounts",JSONObject().put("binding","binding").put("connections",JSONArray().put(JSONObject().put("id","a").put("name","Bewaren").put("operations",JSONArray().put("email.messages.send")))));store.cache(scope,"folders",JSONObject().put("items",JSONArray().put(JSONObject().put("id","inbox").put("role","inbox").put("name","Recent"))));store.cache(scope,"page:inbox",JSONObject().put("items",JSONArray().put(JSONObject().put("id","one").put("subject","Bewaren").put("text","Actual provider text"))));workspace=EmailWorkspace(activity,transport);activity.setContentView(workspace);await{all(workspace).filterIsInstance<ListView>().first{it.tag=="email.messages"}.adapter?.count==1}}
 @After fun cleanup(){PopupRegistry.active().reversed().forEach{it.dismiss()};activity.setContentView(View(activity));activity.finish();Shadows.shadowOf(Looper.getMainLooper()).idle();val drained=java.util.concurrent.CountDownLatch(1);EmailWorkspace.io.execute{drained.countDown()};assertTrue(drained.await(5,java.util.concurrent.TimeUnit.SECONDS));store.close()}
 @Test fun openComposerAndRestoredDraftKeepContentsCursorVersionAndAccount(){workspace.compose();await{PopupRegistry.active().isNotEmpty()};var dialog=PopupRegistry.active().last() as AlertDialog;var fields=all(dialog.window!!.decorView).filterIsInstance<EditText>();fields.first{it.contentDescription=="Aan (komma-gescheiden)"}.setText("self@example.invalid");fields.first{it.contentDescription=="Onderwerp"}.setText("Bewaren");val body=fields.first{it.contentDescription=="Bericht"};body.setText("Actual message draft");body.setSelection(2,8);val reads=transport.reads;Ui.setLanguage(activity,"en");assertEquals("Actual message draft",body.text.toString());assertEquals(2,body.selectionStart);assertEquals(8,body.selectionEnd);assertEquals("Message",body.hint.toString());assertTrue(dialog.getButton(-1).text.toString().startsWith("Send"));assertEquals(reads,transport.reads);assertEquals(0,transport.writes);dialog.getButton(-2).performClick();await{store.draft(scope,"new")?.optString("text")=="Actual message draft"};val version=store.draft(scope,"new")!!.getString("version");workspace.compose();await{PopupRegistry.active().isNotEmpty()};dialog=PopupRegistry.active().last() as AlertDialog;fields=all(dialog.window!!.decorView).filterIsInstance<EditText>();assertEquals("Bewaren",fields.first{it.contentDescription=="Subject"}.text.toString());Ui.setLanguage(activity,"nl");Ui.setLanguage(activity,"en");dialog.getButton(-2).performClick();await{store.draft(scope,"new")?.optString("version")==version};assertEquals(version,store.draft(scope,"new")!!.getString("version"));assertEquals("a",workspace.feedbackContext().getString("account"));assertTrue(all(workspace).filterIsInstance<TextView>().any{it.text.toString()=="Bewaren"});assertEquals(0,transport.writes)}
}
