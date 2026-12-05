package nl.tader.email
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27],qualifiers="land-xhdpi")
class EmailKeysTest{
 // ---- pure key map ----
 @Test fun gmailKeysMapToRegisteredCommandIds(){
  val map=EmailKeyMap{0L}
  val expected=mapOf('c' to "email.new",'r' to "email.reply",'a' to "email.replyAll",'f' to "email.forward",'e' to "email.archive",'#' to "email.trash",'s' to "email.flag",'v' to "email.move",'I' to "email.markRead",'U' to "email.markUnread",'j' to "email.next",'k' to "email.previous",'x' to "email.toggle",'o' to "email.open",'u' to "email.back",'/' to "email.search",'?' to "email.help")
  expected.forEach{(ch,id)->assertEquals("key $ch",id,map.resolve(ch,0,false))}
  assertEquals("email.open",map.resolve(0.toChar(),KeyEvent.KEYCODE_ENTER,false))
  assertNull("Enter belongs to the reader text",map.resolve(0.toChar(),KeyEvent.KEYCODE_ENTER,true))
  assertNull("Esc in the list is not ours",map.resolve(0.toChar(),KeyEvent.KEYCODE_ESCAPE,false))
  assertEquals("email.back",map.resolve(0.toChar(),KeyEvent.KEYCODE_ESCAPE,true))
  assertNull(map.resolve('z',KeyEvent.KEYCODE_Z,false))
 }
 @Test fun twoKeySequencesResolveWithinOneSecondAndExpire(){
  var now=0L;val map=EmailKeyMap{now}
  assertEquals(EmailKeyMap.PENDING,map.resolve('g',0,false));now=900;assertEquals("email.go.inbox",map.resolve('i',0,false))
  assertEquals(EmailKeyMap.PENDING,map.resolve('g',0,false));assertEquals("email.go.archive",map.resolve('a',0,false))
  assertEquals(EmailKeyMap.PENDING,map.resolve('g',0,false));assertEquals("email.go.sent",map.resolve('s',0,false))
  assertEquals(EmailKeyMap.PENDING,map.resolve('*',0,false));assertEquals("email.select.all",map.resolve('a',0,false))
  assertEquals(EmailKeyMap.PENDING,map.resolve('*',0,false));assertEquals("email.select.none",map.resolve('n',0,false))
  assertEquals(EmailKeyMap.PENDING,map.resolve('g',0,false));now+=1500;assertEquals("Expired prefix: 'a' is reply-all again","email.replyAll",map.resolve('a',0,false))
  assertEquals(EmailKeyMap.PENDING,map.resolve('g',0,false));assertNull("Unknown second key cancels the sequence",map.resolve('q',0,false));assertEquals("email.flag",map.resolve('s',0,false))
 }
 @Test fun targetsPreferSelectionOverFocusAndDatesAreCompact(){
  assertEquals(listOf("b","c"),EmailFormat.targets(linkedSetOf("b","c"),"a"));assertEquals(listOf("a"),EmailFormat.targets(emptySet(),"a"));assertTrue(EmailFormat.targets(emptySet(),"").isEmpty())
  val now=java.time.ZonedDateTime.of(2026,11,5,16,0,0,0,java.time.ZoneOffset.UTC);val nl=java.util.Locale.forLanguageTag("nl-NL")
  assertEquals("14:02",EmailFormat.shortDate("2026-11-05T14:02:00Z",now,nl));assertTrue(EmailFormat.shortDate("2026-11-04T09:00:00Z",now,nl).startsWith("4 nov"));assertTrue(EmailFormat.shortDate("2025-11-04T09:00:00Z",now,nl).endsWith("2025"));assertEquals("",EmailFormat.shortDate("garbage",now,nl))
  assertEquals(3,EmailFormat.unread(JSONObject().put("unreadCount",3)));assertEquals(2,EmailFormat.unread(JSONObject().put("unreadEmails",2)));assertEquals(0,EmailFormat.unread(JSONObject()))
 }

 // ---- workspace: batches, gating, key dispatch ----
 private lateinit var activity:EpocActivity
 private lateinit var store:EmailStore
 private val scope="https://fixture.invalid\nfixture-binding\na"
 @Before fun setup(){activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();Ui.setLanguage(activity,"nl");activity.deleteDatabase("email.sqlite");store=EmailStore(activity)}
 @After fun cleanup(){PopupRegistry.active().forEach{it.dismiss()};activity.setContentView(View(activity));activity.finish();shadowOf(Looper.getMainLooper()).idle();val drained=java.util.concurrent.CountDownLatch(1);EmailWorkspace.io.execute{drained.countDown()};assertTrue(drained.await(5,java.util.concurrent.TimeUnit.SECONDS));store.close()}
 private fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
 private fun waitFor(check:()->Boolean){val deadline=System.currentTimeMillis()+5000;while(System.currentTimeMillis()<deadline){shadowOf(Looper.getMainLooper()).idle();if(check())return;Thread.yield()};assertTrue("Async Email result did not arrive",check())}
 private fun messages(w:View)=all(w).filterIsInstance<ListView>().first{it.tag=="email.messages"}
 private class Batch(val operations:List<String>,val archive:Boolean=true):EmailTransport{
  val posts=mutableListOf<JSONObject>()
  var onPost:((JSONObject,(JSONObject)->Unit,(String)->Unit)->Unit)?=null
  var folderSpecific=false
  var includeSecondAccount=false
  override fun url()="https://fixture.invalid";override fun configured()=true
  override fun request(path:String,body:JSONObject?,success:(JSONObject)->Unit,failure:(String)->Unit){val uri=android.net.Uri.parse(path)
   when{
    body!=null->{posts+=JSONObject(body.toString());val hook=onPost;if(hook==null)success(JSONObject().put("opId",body.getString("opId")).put("status","accepted"))else hook(body,success,failure)}
    path=="/v1/email/accounts"->success(JSONObject().put("binding","fixture-binding").put("connections",JSONArray((if(includeSecondAccount)listOf("a","b")else listOf("a")).map{JSONObject().put("id",it).put("name",it).put("operations",JSONArray(operations))})))
    uri.path!!.endsWith("/mailboxes")->success(JSONObject().put("items",JSONArray().put(JSONObject().put("id","inbox").put("name","Inbox").put("role","inbox").put("unreadCount",2)).apply{if(archive)put(JSONObject().put("id","archive").put("name","Archief").put("role","archive"))}.put(JSONObject().put("id","sent").put("name","Verzonden").put("role","sent"))))
    uri.path!!.endsWith("/messages")->success(JSONObject().put("items",JSONArray((if(folderSpecific&&uri.getQueryParameter("collectionId")=="archive")emptyList() else (1..3).toList()).map{JSONObject().put("id","m$it").put("subject",if(uri.path!!.contains("/accounts/b/"))"B subject $it" else "Subject $it").put("text","Body $it").put("isRead",it!=2).put("receivedAt","2026-11-05T10:0$it:00Z")})))
    uri.path!!.contains("/messages/")->success(JSONObject().put("id",uri.lastPathSegment).put("subject","Subject").put("text","Body").put("isRead",true))
    else->failure("unexpected fixture route")
   }
  }
 }
 private val all=listOf("email.messages.send","email.messages.reply","email.messages.forward","email.messages.update","email.messages.move","email.messages.trash")
 private fun start(fixture:Batch):EmailWorkspace{val w=EmailWorkspace(activity,fixture);activity.setContentView(w);waitFor{messages(w).adapter?.count==3};return w}
 private fun run(w:EmailWorkspace,id:String){val c=w.menuCommands().first{it.id==id};assertTrue("$id enabled",c.enabledNow?.invoke()!=false);c.action()}
 private fun key(w:EmailWorkspace,code:Int,meta:Int=0){w.dispatchKeyEvent(KeyEvent(0,0,KeyEvent.ACTION_DOWN,code,0,meta));w.dispatchKeyEvent(KeyEvent(0,0,KeyEvent.ACTION_UP,code,0,meta))}
 @Test fun archiveBatchWritesOneActionPerMessageWithDistinctOpIdsAndReceipts(){
  val fixture=Batch(all);val w=start(fixture)
  run(w,"email.select.all");assertTrue(w.statusText().toString().startsWith("3 geselecteerd"))
  run(w,"email.archive");waitFor{fixture.posts.size==3}
  assertEquals(3,fixture.posts.map{it.getString("opId")}.toSet().size)
  fixture.posts.forEach{assertEquals("email.messages.move",it.getString("operation"));assertEquals("archive",it.getJSONObject("arguments").getString("destinationId"));assertEquals("inbox",it.getJSONObject("arguments").getString("sourceCollectionId"))}
  assertEquals(setOf("m1","m2","m3"),fixture.posts.map{it.getJSONObject("arguments").getString("id")}.toSet())
  waitFor{store.outbox(scope).size==3&&store.outbox(scope).all{it.getString("status")=="accepted"}}
  assertFalse("Selection cleared after the batch",w.statusText().toString().contains("geselecteerd"))
 }
 @Test fun archiveImmediatelyHidesRowsAndRestoresOnlyFailuresDespiteRefresh(){
  val fixture=Batch(all);val responses=linkedMapOf<String,(String)->Unit>()
  fixture.onPost={body,success,failure->val id=body.getJSONObject("arguments").getString("id");responses[id]={state->if(state=="offline")failure("offline")else success(JSONObject().put("opId",body.getString("opId")).put("status",state))}}
  val w=start(fixture);run(w,"email.select.all");run(w,"email.archive")
  assertEquals("Rows disappear before any response",0,messages(w).adapter.count)
  waitFor{responses.size==3};w.refresh();waitFor{messages(w).adapter.count==0}
  responses.getValue("m1")("accepted");responses.getValue("m2")("rejected");responses.getValue("m3")("uncertain")
  waitFor{messages(w).adapter.count==2}
  val subjects=(0 until messages(w).adapter.count).map{messages(w).adapter.getItem(it).toString().substringBefore("\n")}
  assertEquals(listOf("Subject 2","Subject 3"),subjects)
  assertTrue("Accepted row stays hidden even if server refresh is stale",subjects.none{it=="Subject 1"})
  assertEquals(3,fixture.posts.size)
 }
 @Test fun archiveNetworkFailureRestoresRowAndLeavesWarning(){
  val fixture=Batch(all);var fail:((String)->Unit)?=null;fixture.onPost={_,_,failure->fail=failure}
  val w=start(fixture);run(w,"email.next");run(w,"email.archive");assertEquals(2,messages(w).adapter.count)
  waitFor{fail!=null};fail!!("offline");waitFor{messages(w).adapter.count==3}
  assertEquals(1,fixture.posts.size)
 }
 @Test fun archiveFailureAfterChangingFoldersDoesNotRestoreIntoWrongFolder(){
  val fixture=Batch(all);fixture.folderSpecific=true;var fail:((String)->Unit)?=null;fixture.onPost={_,_,failure->fail=failure}
  val w=start(fixture);run(w,"email.next");run(w,"email.archive");waitFor{fail!=null};run(w,"email.go.archive");waitFor{w.feedbackContext().optString("collection")=="archive"&&messages(w).adapter.count==0}
  fail!!("offline");assertEquals("No inbox row in archive folder",0,messages(w).adapter.count)
  run(w,"email.go.inbox");waitFor{w.feedbackContext().optString("collection")=="inbox"&&messages(w).adapter.count==3}
 }
 @Test fun delayedArchiveFailureDoesNotLeakIntoAnotherAccountWithTheSameMessageIds(){
  val fixture=Batch(all);fixture.includeSecondAccount=true;var fail:((String)->Unit)?=null;fixture.onPost={_,_,failure->fail=failure};val w=start(fixture)
  run(w,"email.next");run(w,"email.archive");waitFor{fail!=null};w.accounts();val dialog=PopupRegistry.active().last() as android.app.AlertDialog;dialog.listView.performItemClick(null,1,1);dialog.dismiss();waitFor{w.feedbackContext().optString("account")=="b"&&messages(w).adapter.count==3&&messages(w).adapter.getItem(0).toString().contains("B subject")}
  fail!!("offline");assertEquals(3,messages(w).adapter.count);assertTrue((0 until 3).all{messages(w).adapter.getItem(it).toString().contains("B subject")})
  w.accounts();val back=PopupRegistry.active().last() as android.app.AlertDialog;back.listView.performItemClick(null,0,0);back.dismiss();waitFor{w.feedbackContext().optString("account")=="a"&&messages(w).adapter.count==3};assertTrue((0 until 3).all{messages(w).adapter.getItem(it).toString().contains("Subject")})
 }
 @Test fun pendingFlagDoesNotLeakIntoAnotherAccountWithTheSameMessageId(){
  val fixture=Batch(all);fixture.includeSecondAccount=true;var reply:((JSONObject)->Unit)?=null;fixture.onPost={_,success,_->reply=success};val w=start(fixture);run(w,"email.next");run(w,"email.flag");waitFor{reply!=null}
  w.accounts();val dialog=PopupRegistry.active().last() as android.app.AlertDialog;dialog.listView.performItemClick(null,1,1);dialog.dismiss();waitFor{w.feedbackContext().optString("account")=="b"&&messages(w).adapter.count==3};run(w,"email.next");assertFalse(w.menuCommands().first{it.id=="email.flag"}.checkedNow!!.invoke())
  reply!!(JSONObject().put("status","rejected").put("code","fixture"));assertFalse("Another account's receipt must not change this account",w.menuCommands().first{it.id=="email.flag"}.checkedNow!!.invoke())
 }
 @Test fun trashDisappearsImmediatelyAndReturnsWhenRejected(){
  val fixture=Batch(all);var reply:((JSONObject)->Unit)?=null;fixture.onPost={_,success,_->reply=success};val w=start(fixture);run(w,"email.next");run(w,"email.trash")
  assertEquals("Removed before provider response",2,messages(w).adapter.count);waitFor{reply!=null};reply!!(JSONObject().put("status","rejected").put("code","fixture"));assertEquals(3,messages(w).adapter.count)
 }
 @Test fun moveDisappearsImmediatelyAndReturnsOnNetworkFailure(){
  val fixture=Batch(all);var fail:((String)->Unit)?=null;fixture.onPost={_,_,failure->fail=failure};val w=start(fixture);run(w,"email.next");run(w,"email.move")
  val dialog=PopupRegistry.active().last() as android.app.AlertDialog;dialog.listView.performItemClick(null,0,0);dialog.dismiss();assertEquals("Moved before provider response",2,messages(w).adapter.count)
  waitFor{fail!=null};fail!!("offline");assertEquals(3,messages(w).adapter.count)
 }
 @Test fun flagChangesImmediatelyAndRejectedActionRestoresOldValue(){
  val fixture=Batch(all);var reply:((JSONObject)->Unit)?=null;fixture.onPost={_,success,_->reply=success};val w=start(fixture);run(w,"email.next")
  val flag=w.menuCommands().first{it.id=="email.flag"};assertFalse(flag.checkedNow!!.invoke());run(w,"email.flag");assertTrue("Flag must update before provider response",flag.checkedNow!!.invoke())
  waitFor{reply!=null};reply!!(JSONObject().put("status","rejected").put("code","fixture"));assertFalse("Rejected flag must be restored",flag.checkedNow!!.invoke())
 }
 @Test fun overlappingFlagEditsRetainEarlierAcceptedValueWhenLaterEditFails(){
  val fixture=Batch(all);val replies=mutableListOf<(JSONObject)->Unit>();fixture.onPost={_,success,_->replies+=success};val w=start(fixture);run(w,"email.next")
  val flag=w.menuCommands().first{it.id=="email.flag"};run(w,"email.flag");assertTrue(flag.checkedNow!!.invoke());run(w,"email.flag");assertFalse(flag.checkedNow!!.invoke())
  waitFor{replies.size==1};assertEquals("Second write must await the first receipt",1,fixture.posts.size);replies[0](JSONObject().put("status","accepted"));assertFalse("Newest pending edit remains visible",flag.checkedNow!!.invoke());waitFor{replies.size==2};replies[1](JSONObject().put("status","rejected"));assertTrue("Earlier accepted edit survives later failure",flag.checkedNow!!.invoke())
 }
 @Test fun olderFlagFailureDoesNotUndoNewerAcceptedEdit(){
  val fixture=Batch(all);val replies=mutableListOf<(JSONObject)->Unit>();fixture.onPost={_,success,_->replies+=success};val w=start(fixture);run(w,"email.next")
  val flag=w.menuCommands().first{it.id=="email.flag"};run(w,"email.flag");run(w,"email.flag");waitFor{replies.size==1};replies[0](JSONObject().put("status","rejected"));waitFor{replies.size==2};replies[1](JSONObject().put("status","accepted"));assertFalse("An older failure must not undo a newer edit",flag.checkedNow!!.invoke())
 }
 @Test fun uncertainUpdateDoesNotDispatchQueuedUpdate(){
  val fixture=Batch(all);val replies=mutableListOf<(JSONObject)->Unit>();fixture.onPost={_,success,_->replies+=success};val w=start(fixture);run(w,"email.next");run(w,"email.flag");run(w,"email.flag")
  waitFor{replies.size==1};replies[0](JSONObject().put("status","uncertain"));val drained=java.util.concurrent.CountDownLatch(1);EmailWorkspace.io.execute{drained.countDown()};assertTrue(drained.await(5,java.util.concurrent.TimeUnit.SECONDS));shadowOf(Looper.getMainLooper()).idle();assertEquals("A later update must not be sent after an uncertain outcome",1,fixture.posts.size);waitFor{store.outbox(scope).size==2&&store.outbox(scope).map{it.getString("status")}.toSet()==setOf("uncertain","rejected")}
 }
 @Test fun readStateChangesImmediatelyAndRejectedActionRestoresOldValue(){
  val fixture=Batch(all);var reply:((JSONObject)->Unit)?=null;fixture.onPost={_,success,_->reply=success};val w=start(fixture);run(w,"email.next")
  val read=w.menuCommands().first{it.id=="email.read"};val before=read.checkedNow!!.invoke();run(w,if(before)"email.markUnread" else "email.markRead");assertEquals("Read state must update immediately",!before,read.checkedNow!!.invoke())
  waitFor{reply!=null};reply!!(JSONObject().put("status","rejected").put("code","fixture"));assertEquals("Rejected update must be restored",before,read.checkedNow!!.invoke())
 }
 @Test fun flagTrashAndForwardAreGatedByAccountOperationsAndArchiveRole(){
  var w=start(Batch(listOf("email.messages.send","email.messages.reply")))
  run(w,"email.next")
  listOf("email.archive","email.trash","email.flag","email.forward","email.move","email.markRead").forEach{id->assertFalse("$id must be gated",w.menuCommands().first{it.id==id}.enabledNow!!.invoke())}
  assertTrue(w.menuCommands().first{it.id=="email.reply"}.enabledNow!!.invoke())
  activity.setContentView(View(activity));w=start(Batch(all,archive=false));run(w,"email.next")
  assertFalse("No archive-role mailbox: archive disabled",w.menuCommands().first{it.id=="email.archive"}.enabledNow!!.invoke())
  assertTrue(w.menuCommands().first{it.id=="email.trash"}.enabledNow!!.invoke());assertTrue(w.menuCommands().first{it.id=="email.forward"}.enabledNow!!.invoke())
 }
 @Test fun gmailKeysDriveFocusSelectionFlagTrashAndReader(){
  val fixture=Batch(all);val w=start(fixture)
  repeat(3){key(w,KeyEvent.KEYCODE_K)};key(w,KeyEvent.KEYCODE_S);waitFor{fixture.posts.size==1}
  fixture.posts.last().let{assertEquals("email.messages.update",it.getString("operation"));assertEquals("m1",it.getJSONObject("arguments").getString("id"));assertTrue(it.getJSONObject("arguments").getJSONObject("changes").getBoolean("isFlagged"))}
  key(w,KeyEvent.KEYCODE_X);key(w,KeyEvent.KEYCODE_J);key(w,KeyEvent.KEYCODE_X);assertTrue(w.statusText().toString().startsWith("2 geselecteerd"))
  key(w,KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.META_SHIFT_ON);assertTrue("Shift+Down extends",w.statusText().toString().startsWith("3 geselecteerd"))
  key(w,KeyEvent.KEYCODE_8,KeyEvent.META_SHIFT_ON);key(w,KeyEvent.KEYCODE_N);assertFalse(w.statusText().toString().contains("geselecteerd"))
  key(w,KeyEvent.KEYCODE_X);key(w,KeyEvent.KEYCODE_K);key(w,KeyEvent.KEYCODE_X);key(w,KeyEvent.KEYCODE_3,KeyEvent.META_SHIFT_ON);waitFor{fixture.posts.size==3}
  assertEquals(listOf("email.messages.trash","email.messages.trash"),fixture.posts.drop(1).map{it.getString("operation")});assertEquals(2,fixture.posts.drop(1).map{it.getString("opId")}.toSet().size)
  key(w,KeyEvent.KEYCODE_O);assertTrue("o opens the full-screen reader",w.menuCommands().first{it.id=="email.back"}.enabledNow!!.invoke());assertEquals(View.GONE,messages(w).visibility.let{(messages(w).parent as View).visibility})
  key(w,KeyEvent.KEYCODE_U);assertFalse(w.menuCommands().first{it.id=="email.back"}.enabledNow!!.invoke());assertEquals(View.VISIBLE,(messages(w).parent as View).visibility)
 }
 @Test fun sidebarTogglePersistsAndShowsUnreadCounts(){
  val w=start(Batch(all));val boxes=all(w).filterIsInstance<ListView>().first{it.tag=="email.mailboxes"};waitFor{boxes.adapter.count==3}
  val sidebar=boxes.parent as View;val before=sidebar.visibility;run(w,"email.folders");assertNotEquals(before,sidebar.visibility)
  assertEquals(sidebar.visibility==View.VISIBLE,activity.getSharedPreferences("email-ui",0).getBoolean("sidebar",true))
  run(w,"email.folders");assertEquals(before,sidebar.visibility)
  run(w,"email.go.sent");assertEquals("sent",w.feedbackContext().getString("collection"))
 }
 // ---- exact request bodies against Switchboard email-v1 (v0.9.0 server/contracts/email-v1.json, additionalProperties:false) ----
 private fun canon(v:Any?):String=when(v){is JSONObject->v.keys().asSequence().sorted().joinToString(",","{","}"){"\"$it\":"+canon(v.get(it))};is JSONArray->(0 until v.length()).joinToString(",","[","]"){canon(v.get(it))};is String->JSONObject.quote(v);else->v.toString()}
 private fun assertArgs(expected:String,post:JSONObject)=assertEquals(post.getString("operation"),canon(JSONObject(expected)),canon(post.getJSONObject("arguments")))
 private fun composeAndSend(w:EmailWorkspace,command:String,to:String?,text:String){run(w,command);waitFor{PopupRegistry.active().isNotEmpty()};val d=PopupRegistry.active().last() as android.app.AlertDialog;val fields=all(d.window!!.decorView).filterIsInstance<EditText>();if(to!=null)fields.first{it.contentDescription=="Aan (komma-gescheiden)"}.setText(to);fields.first{it.contentDescription=="Bericht"}.setText(text);d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();waitFor{!d.isShowing}}
 @Test fun writeBodiesUseContractArgumentNamesOnly(){
  val fixture=Batch(all);val w=start(fixture);run(w,"email.next")
  composeAndSend(w,"email.reply",null,"Thanks");waitFor{fixture.posts.size==1}
  val id=fixture.posts[0].getJSONObject("arguments").getString("id");assertTrue(id in setOf("m1","m2","m3"))
  composeAndSend(w,"email.replyAll",null,"All");waitFor{fixture.posts.size==2}
  composeAndSend(w,"email.forward","b@example.org, c@example.org","FYI");waitFor{fixture.posts.size==3}
  run(w,"email.flag");waitFor{fixture.posts.size==4}
  run(w,"email.trash");waitFor{fixture.posts.size==5}
  run(w,"email.next");val moved=EmailFormat.targets(emptySet(),w.feedbackContext().optString("messageId").ifEmpty{null})
  run(w,"email.move");waitFor{PopupRegistry.active().isNotEmpty()};val d=PopupRegistry.active().last() as android.app.AlertDialog
  assertEquals("Sent is not a move destination; open mailbox excluded",listOf("Archief"),(0 until d.listView.adapter.count).map{d.listView.adapter.getItem(it).toString()})
  d.listView.performItemClick(null,0,0);waitFor{fixture.posts.size==6}
  val p=fixture.posts
  assertEquals(listOf("email.messages.reply","email.messages.reply","email.messages.forward","email.messages.update","email.messages.trash","email.messages.move"),p.map{it.getString("operation")})
  assertArgs("""{"id":"$id","text":"Thanks"}""",p[0])
  assertArgs("""{"id":"$id","text":"All","replyAll":true}""",p[1])
  assertArgs("""{"id":"$id","text":"FYI","to":[{"address":"b@example.org"},{"address":"c@example.org"}]}""",p[2])
  assertArgs("""{"id":"$id","changes":{"isFlagged":true}}""",p[3])
  assertArgs("""{"id":"$id"}""",p[4])
  val movedId=p[5].getJSONObject("arguments").getString("id");if(moved.isNotEmpty())assertEquals(moved.single(),movedId)
  assertArgs("""{"id":"$movedId","destinationId":"archive","sourceCollectionId":"inbox"}""",p[5])
  p.forEach{assertEquals("fixture-binding",it.getString("binding"));assertTrue(it.getString("opId").isNotEmpty())};assertEquals(6,p.map{it.getString("opId")}.toSet().size)
 }
 @Test fun moveArgsNeverSendAnEmptySourceAndTargetsSkipSystemMailboxes(){
  assertEquals(canon(JSONObject("""{"id":"m","destinationId":"d","sourceCollectionId":"inbox"}""")),canon(EmailFormat.moveArgs("m","d","inbox",null)))
  assertEquals("Unknown source is omitted, not empty",canon(JSONObject("""{"id":"m","destinationId":"d"}""")),canon(EmailFormat.moveArgs("m","d","",JSONObject())))
  assertEquals("Single membership is the source",canon(JSONObject("""{"id":"m","destinationId":"d","sourceCollectionId":"INBOX"}""")),canon(EmailFormat.moveArgs("m","d","",JSONObject("""{"collectionIds":["INBOX"]}"""))))
  assertEquals("Ambiguous label membership is omitted",canon(JSONObject("""{"id":"m","destinationId":"d"}""")),canon(EmailFormat.moveArgs("m","d","",JSONObject("""{"collectionIds":["INBOX","Label_1"]}"""))))
  fun box(json:String)=JSONObject(json)
  assertTrue(EmailFormat.moveTarget(box("""{"id":"Label_1","kind":"label","role":null,"canWrite":true}"""),"INBOX"))
  assertTrue(EmailFormat.moveTarget(box("""{"id":"archive","role":"archive"}"""),"inbox"))
  listOf("""{"id":"INBOX","role":"inbox"}""","""{"id":"TRASH","role":"trash"}""","""{"id":"DRAFT","role":"drafts"}""","""{"id":"SENT","role":"sent"}""","""{"id":"x","kind":"virtual"}""","""{"id":"y","canWrite":false}""","""{"id":""}""").forEach{assertFalse(it,EmailFormat.moveTarget(box(it),"INBOX"))}
 }

 /** Gmail-shaped account: Switchboard lists a writable ARCHIVE label with role archive; messages carry label sets. */
 private class GmailShape:EmailTransport{
  val posts=mutableListOf<JSONObject>()
  override fun url()="https://fixture.invalid";override fun configured()=true
  override fun request(path:String,body:JSONObject?,success:(JSONObject)->Unit,failure:(String)->Unit){val uri=android.net.Uri.parse(path)
   fun box(id:String,role:String?)=JSONObject().put("id",id).put("name",id).put("kind","label").put("role",role?:JSONObject.NULL).put("canWrite",true)
   fun mail(id:String,vararg labels:String)=JSONObject().put("id",id).put("subject",id).put("text","Body").put("isRead",true).put("collectionIds",JSONArray(labels.toList())).put("receivedAt","2026-11-05T10:00:00Z")
   when{
    body!=null->{posts+=JSONObject(body.toString());success(JSONObject().put("opId",body.getString("opId")).put("status","accepted"))}
    path=="/v1/email/accounts"->success(JSONObject().put("binding","fixture-binding").put("connections",JSONArray().put(JSONObject().put("id","a").put("name","a").put("operations",JSONArray(listOf("email.messages.move","email.messages.trash"))))))
    uri.path!!.endsWith("/mailboxes")->success(JSONObject().put("items",JSONArray(listOf(box("ARCHIVE","archive"),box("INBOX","inbox"),box("Label_work",null),box("SENT","sent")))))
    uri.path!!.endsWith("/messages")->success(JSONObject().put("items",JSONArray(listOf(mail("m1","INBOX","UNREAD","Label_work"),mail("m2","INBOX","STARRED"),mail("m3","Label_work","ARCHIVE")))))
    else->failure("unexpected fixture route")
   }
  }
 }
 @Test fun gmailArchiveMovesToTheArchiveLabelFromInboxAndSkipsArchivedMessages(){
  val fixture=GmailShape();val w=EmailWorkspace(activity,fixture);activity.setContentView(w);waitFor{messages(w).adapter?.count==3}
  run(w,"email.select.all");run(w,"email.archive");waitFor{fixture.posts.size==2};shadowOf(Looper.getMainLooper()).idle()
  assertEquals("Already archived m3 is not written",2,fixture.posts.size)
  fixture.posts.forEach{assertEquals("email.messages.move",it.getString("operation"))}
  assertEquals(setOf(canon(JSONObject("""{"id":"m1","destinationId":"ARCHIVE","sourceCollectionId":"INBOX"}""")),canon(JSONObject("""{"id":"m2","destinationId":"ARCHIVE","sourceCollectionId":"INBOX"}"""))),fixture.posts.map{canon(it.getJSONObject("arguments"))}.toSet())
 }
 @Test fun archiveArgsUseTheInboxAsSourceAndSkipArchivedMessages(){
  fun msg(vararg ids:String)=JSONObject().put("collectionIds",JSONArray(ids.toList()))
  assertEquals("Gmail label view: the inbox is the source, the label stays",canon(JSONObject("""{"id":"m","destinationId":"ARCHIVE","sourceCollectionId":"INBOX"}""")),canon(EmailFormat.archiveArgs("m","ARCHIVE","INBOX","Label_work",msg("INBOX","Label_work"))!!))
  assertEquals("Outlook user folder: the open folder is the source",canon(JSONObject("""{"id":"m","destinationId":"arch","sourceCollectionId":"projects"}""")),canon(EmailFormat.archiveArgs("m","arch","inbox","projects",msg("projects"))!!))
  assertEquals("No open mailbox, single folder membership",canon(JSONObject("""{"id":"m","destinationId":"arch","sourceCollectionId":"inbox"}""")),canon(EmailFormat.archiveArgs("m","arch","inbox","",msg("inbox"))!!))
  assertEquals("Unknown message keeps moveArgs behaviour",canon(JSONObject("""{"id":"m","destinationId":"arch","sourceCollectionId":"inbox"}""")),canon(EmailFormat.archiveArgs("m","arch","inbox","inbox",null)!!))
  assertNull("Already archived: nothing to write",EmailFormat.archiveArgs("m","ARCHIVE","INBOX","Label_work",msg("Label_work","ARCHIVE")))
  assertNull(EmailFormat.archiveArgs("m","arch","inbox","",msg("arch")))
 }
}
