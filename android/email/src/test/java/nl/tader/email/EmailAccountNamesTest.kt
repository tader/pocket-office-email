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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Display names come from the web UI (server `displayName`); everything stays keyed by the connection id. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27],qualifiers="land-xhdpi")
class EmailAccountNamesTest{
 private lateinit var activity:EpocActivity
 @Before fun setup(){activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();Ui.setLanguage(activity,"nl");activity.deleteDatabase("email.sqlite")}
 @After fun cleanup(){PopupRegistry.active().forEach{it.dismiss()};activity.setContentView(View(activity));activity.finish();shadowOf(Looper.getMainLooper()).idle();val drained=java.util.concurrent.CountDownLatch(1);EmailWorkspace.io.execute{drained.countDown()};assertTrue(drained.await(5,java.util.concurrent.TimeUnit.SECONDS))}
 private fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
 private fun waitFor(check:()->Boolean){val deadline=System.currentTimeMillis()+5000;while(System.currentTimeMillis()<deadline){shadowOf(Looper.getMainLooper()).idle();if(check())return;Thread.yield()};assertTrue(check())}
 private class Server:EmailTransport{
  /** id to displayName; ids missing from the map are disabled on the server and not returned. */
  var names=linkedMapOf("conn-a" to "Werk","conn-b" to "")
  override fun url()="https://names.invalid";override fun configured()=true
  override fun request(path:String,body:JSONObject?,success:(JSONObject)->Unit,failure:(String)->Unit){val uri=android.net.Uri.parse(path)
   when{
    path=="/v1/email/accounts"->success(JSONObject().put("binding","stable-binding").put("connections",JSONArray(names.map{(id,shown)->JSONObject().put("id",id).put("name","outlook-mail-$id").apply{if(shown.isNotEmpty())put("displayName",shown)}.put("operations",JSONArray(listOf("email.messages.list","email.messages.send")))})))
    uri.path!!.endsWith("/mailboxes")->success(JSONObject().put("items",JSONArray().put(JSONObject().put("id","inbox").put("name","Inbox").put("role","inbox"))).put("coverage",JSONObject().put("complete",true)))
    uri.path!!.endsWith("/messages")->success(JSONObject().put("items",JSONArray().put(JSONObject().put("id","m").put("subject","S").put("text","T"))).put("coverage",JSONObject().put("complete",true)))
    else->failure("unexpected")
   }
  }
 }
 private fun pickerItems(workspace:EmailWorkspace):List<String>{workspace.accounts();val d=PopupRegistry.active().last() as AlertDialog;val items=(0 until d.listView.adapter.count).map{d.listView.adapter.getItem(it).toString()};d.dismiss();return items}
 @Test fun accountNameFallsBackFromDisplayNameToNameToId(){
  assertEquals("Werk",EmailFormat.accountName(JSONObject().put("id","x").put("name","outlook-mail-example").put("displayName","Werk")))
  assertEquals("outlook-mail-example",EmailFormat.accountName(JSONObject().put("id","x").put("name","outlook-mail-example").put("displayName"," ")))
  assertEquals("x",EmailFormat.accountName(JSONObject().put("id","x")))
  assertEquals("",EmailFormat.accountName(null))
 }
 @Test fun renameIsPickedUpLiveWithoutLosingSelectionFolderOrDrafts(){
  val server=Server();val workspace=EmailWorkspace(activity,server);activity.setContentView(workspace)
  waitFor{workspace.feedbackContext().optString("collection")=="inbox"}
  assertEquals(listOf("Werk","outlook-mail-conn-b"),pickerItems(workspace))
  // Select the second account, then rename it on the server.
  workspace.accounts();var d=PopupRegistry.active().last() as AlertDialog;d.listView.performItemClick(null,1,1);d.dismiss()
  waitFor{workspace.feedbackContext().optString("account")=="conn-b"&&workspace.feedbackContext().optString("collection")=="inbox"}
  val scope="https://names.invalid\nstable-binding\nconn-b";EmailStore(activity).use{it.draft(scope,"new",JSONObject().put("text","kept"))}
  server.names["conn-b"]="Privé";workspace.refreshFromLive("email",null)
  waitFor{pickerItems(workspace)==listOf("Werk","Privé")}
  assertEquals("conn-b",workspace.feedbackContext().getString("account"));assertEquals("inbox",workspace.feedbackContext().getString("collection"))
  EmailStore(activity).use{assertEquals("kept",it.draft(scope,"new")!!.getString("text"))}
  // Compose shows the display name as From; the outbox title names the account too.
  workspace.compose();waitFor{PopupRegistry.active().isNotEmpty()};val compose=PopupRegistry.active().last() as AlertDialog
  assertEquals("Van: Privé",all(compose.window!!.decorView).filterIsInstance<TextView>().first{it.tag=="email.compose.from"}.text.toString());compose.dismiss()
  workspace.outbox();waitFor{PopupRegistry.active().any{it.isShowing&&it!==compose}}
  val outbox=PopupRegistry.active().last() as AlertDialog;assertTrue(all(outbox.window!!.decorView).filterIsInstance<TextView>().any{it.text.toString().endsWith("· Privé")});outbox.dismiss()
 }
 @Test fun disabledAccountDisappearsAndSelectionMovesToAnEnabledOne(){
  val server=Server();val workspace=EmailWorkspace(activity,server);activity.setContentView(workspace)
  waitFor{workspace.feedbackContext().optString("collection")=="inbox"}
  workspace.accounts();val d=PopupRegistry.active().last() as AlertDialog;d.listView.performItemClick(null,1,1);d.dismiss()
  waitFor{workspace.feedbackContext().optString("account")=="conn-b"}
  server.names.remove("conn-b");workspace.refreshFromLive("email",null)
  waitFor{workspace.feedbackContext().optString("account")=="conn-a"}
  assertEquals(listOf("Werk"),pickerItems(workspace))
 }
}
