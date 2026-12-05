package nl.tader.email
import android.app.AlertDialog
import android.graphics.*
import android.os.*
import android.text.*
import android.view.*
import android.widget.*
import nl.tader.toolkit.*
import org.json.*
import java.net.URLEncoder

class EmailApp:EpocApp{
 override val name="Email"
 override fun create(host:EpocHost):View{val workspace=EmailWorkspace(host);host.commands(emptyList());return host.shell(name,ContentZoom(host.activity,name,workspace),workspace.rightCommands(),workspace)}
}

private const val SEND="email.messages.send";private const val REPLY="email.messages.reply";private const val FORWARD="email.messages.forward";private const val UPDATE="email.messages.update";private const val MOVE="email.messages.move";private const val TRASH="email.messages.trash"
/** Full-screen two-mode mail: a message table (optional mailbox sidebar) or a full-screen reader. */
internal class EmailWorkspace(private val host:EpocHost,private val transport:EmailTransport=PocketEmailTransport(host.activity)):LinearLayout(host.activity),FeedbackContextProvider,AgentContextProvider,LiveRefreshProvider,EpocCommandProvider,EpocStatusProvider{
 internal companion object{val io=java.util.concurrent.Executors.newSingleThreadExecutor()}
 private val commands by lazy {listOf(
  EpocCommand("Nieuw bericht",id="email.new",shortcutKey=KeyEvent.KEYCODE_N,shortcutLabel="Ctrl+N · c",enabledNow={account.isNotEmpty()&&SEND in operations}){compose()},
  EpocCommand("Vernieuwen",id="email.refresh",shortcutKey=KeyEvent.KEYCODE_F5,shortcutLabel="F5"){refresh()},
  EpocCommand("Uitgaand",id="email.outbox",enabledNow={account.isNotEmpty()}){outbox()},
  EpocCommand("Beantwoorden",id="email.reply",group="Bericht",shortcutKey=KeyEvent.KEYCODE_R,shortcutLabel="Ctrl+R · r",enabledNow={single()&&REPLY in operations}){compose(true)},
  EpocCommand("Allen beantwoorden",id="email.replyAll",group="Bericht",shortcutKey=KeyEvent.KEYCODE_R,shortcutShift=true,shortcutLabel="Ctrl+Shift+R · a",enabledNow={single()&&REPLY in operations}){compose(true,all=true)},
  EpocCommand("Doorsturen",id="email.forward",group="Bericht",shortcutKey=KeyEvent.KEYCODE_F,shortcutShift=true,shortcutLabel="Ctrl+Shift+F · f",enabledNow={single()&&FORWARD in operations}){compose(forward=true)},
  EpocCommand("Archiveren",id="email.archive",group="Bericht",shortcutKey=KeyEvent.KEYCODE_E,shortcutLabel="Ctrl+E · e",enabledNow={MOVE in operations&&archiveId().isNotEmpty()&&collection!=archiveId()&&targets().any{EmailFormat.archiveArgs(it,archiveId(),inbox(),collection,message(it))!=null}}){archive()},
  EpocCommand("Verwijderen",id="email.trash",group="Bericht",shortcutKey=KeyEvent.KEYCODE_FORWARD_DEL,shortcutLabel="Ctrl+Del · #",enabledNow={targets().isNotEmpty()&&TRASH in operations}){trash()},
  EpocCommand("Markeren ★",id="email.flag",group="Bericht",shortcutLabel="s",enabledNow={targets().isNotEmpty()&&UPDATE in operations},checkedNow={allFlagged()}){flag()},
  EpocCommand("Verplaatsen naar map…",id="email.move",group="Bericht",shortcutLabel="v",enabledNow={targets().isNotEmpty()&&MOVE in operations&&(0 until folderRows.length()).any{EmailFormat.moveTarget(folderRows.getJSONObject(it),collection)}}){move()},
  EpocCommand("Gelezen / ongelezen",id="email.read",group="Bericht",menuPath=listOf("Status"),enabledNow={targets().isNotEmpty()&&UPDATE in operations},checkedNow={targets().isNotEmpty()&&targets().all{message(it)?.optBoolean("isRead",true)==true}}){toggleRead()},
  EpocCommand("Markeer als gelezen",id="email.markRead",group="Bericht",menuPath=listOf("Status"),shortcutLabel="Shift+I",enabledNow={targets().isNotEmpty()&&UPDATE in operations}){setRead(true)},
  EpocCommand("Markeer als ongelezen",id="email.markUnread",group="Bericht",menuPath=listOf("Status"),shortcutLabel="Shift+U",enabledNow={targets().isNotEmpty()&&UPDATE in operations}){setRead(false)},
  EpocCommand("Selecteren",id="email.toggle",group="Bewerken",shortcutLabel="x",enabledNow={!reading&&focusedId().isNotEmpty()},checkedNow={focusedId() in checked}){toggleChecked()},
  EpocCommand("Alles selecteren",id="email.select.all",group="Bewerken",shortcutKey=KeyEvent.KEYCODE_A,shortcutLabel="Ctrl+A · * a",enabledNow={!reading&&shown.isNotEmpty()}){checked.clear();checked.addAll(shown.map{it.optString("id")});renderRows()},
  EpocCommand("Niets selecteren",id="email.select.none",group="Bewerken",shortcutLabel="* n",enabledNow={checked.isNotEmpty()}){checked.clear();renderRows()},
  EpocCommand("Zoeken…",id="email.search",group="Bewerken",shortcutKey=KeyEvent.KEYCODE_F,shortcutLabel="Ctrl+F · /"){search()},
  EpocCommand("Openen",id="email.open",group="Beeld",shortcutLabel="Enter · o",enabledNow={!reading&&focusedId().isNotEmpty()}){message(focusedId())?.let{open(it)}},
  EpocCommand("Terug naar lijst",id="email.back",group="Beeld",shortcutLabel="Esc · u",enabledNow={reading}){back()},
  EpocCommand("Volgende bericht",id="email.next",group="Beeld",shortcutLabel="j",enabledNow={shown.isNotEmpty()}){step(1)},
  EpocCommand("Vorige bericht",id="email.previous",group="Beeld",shortcutLabel="k",enabledNow={shown.isNotEmpty()}){step(-1)},
  EpocCommand("Mappen",id="email.folders",group="Beeld",shortcutKey=KeyEvent.KEYCODE_B,shortcutLabel="Ctrl+B",checkedNow={sidebarOn}){folders()},
  EpocCommand("Accounts…",id="email.accounts",group="Beeld",shortcutKey=KeyEvent.KEYCODE_K,shortcutLabel="Ctrl+K"){accounts()},
  EpocCommand("Oudere berichten",id="email.older",group="Beeld",shortcutKey=KeyEvent.KEYCODE_PAGE_UP,shortcutLabel="Ctrl+PageUp",enabledNow={cursor.isNotEmpty()&&!pageLoading}){older()},
  EpocCommand("Inbox",id="email.go.inbox",group="Beeld",menuPath=listOf("Ga naar"),shortcutLabel="g i",enabledNow={role("inbox").isNotEmpty()}){goTo("inbox")},
  EpocCommand("Archief",id="email.go.archive",group="Beeld",menuPath=listOf("Ga naar"),shortcutLabel="g a",enabledNow={role("archive").isNotEmpty()}){goTo("archive")},
  EpocCommand("Verzonden",id="email.go.sent",group="Beeld",menuPath=listOf("Ga naar"),shortcutLabel="g s",enabledNow={role("sent").isNotEmpty()}){goTo("sent")},
  EpocCommand("Sneltoetsen",id="email.help",group="Beeld",shortcutLabel="?"){help()}
 )}
 private fun command(id:String)=commands.first{it.id==id}
 override fun menuOrder()=AppMenus.order("Email")
 override fun menuCommands()=commands
 fun rightCommands()=listOf("email.new","email.reply","email.archive","email.folders").map{command(it).let{c->if(it=="email.new")c.copy(label="Nieuw")else c}}
 private fun accountRow()=(0 until accountRows.length()).map{accountRows.getJSONObject(it)}.firstOrNull{it.optString("id")==account}
 private fun accountLabel()=EmailFormat.accountName(accountRow()).ifEmpty{Ui.text("Accounts")}
 private val store=EmailStore(context)
 private val prefs=context.getSharedPreferences("email-ui",0)
 private val handler=Handler(Looper.getMainLooper())
 private val boundServer=transport.url()
 private var account=prefs.getString("account:$boundServer","")?:""
 private var binding=""
 private var collection=""
 private var selected=""
 private var selectedMessage:JSONObject?=null
 private var rows=JSONArray()
 private var accountRows=JSONArray()
 private var folderRows=JSONArray()
 private var operations=setOf<String>()
 private var cursor=""
 private var generation=0
 private var pageLoading=false
 // List/reader state: shown = rows after the search filter; focusId is the keyboard row; checked is the multi-selection.
 private data class ArchiveKey(val scope:String,val folder:String,val id:String)
 private data class ArchiveEntry(val row:JSONObject,val position:Int,var accepted:Boolean=false)
 private val optimisticArchives=linkedMapOf<ArchiveKey,ArchiveEntry>()
 private val restoreArchives=linkedMapOf<ArchiveKey,ArchiveEntry>()
 private data class FieldKey(val scope:String,val id:String,val field:String)
 private class FieldEdit(val value:Boolean,var accepted:Boolean=false)
 private val optimisticFields=mutableMapOf<FieldKey,MutableList<FieldEdit>>()
 private class UpdateSlot(val key:Pair<String,String>,val id:String,val done:((String)->Unit)?){var ready:(()->Unit)?=null;var reserved=false;var cancelled=false}
 private val updateQueues=mutableMapOf<Pair<String,String>,ArrayDeque<UpdateSlot>>()
 private fun advanceUpdate(key:Pair<String,String>){updateQueues[key]?.firstOrNull()?.ready?.let{start->updateQueues[key]?.firstOrNull()?.ready=null;start()}}
 private fun finishUpdate(slot:UpdateSlot,outcome:String){
  val queue=updateQueues[slot.key]?:return;if(queue.firstOrNull()!==slot)return;queue.removeFirst()
  if(outcome=="uncertain"){val abandoned=queue.toList();queue.clear();abandoned.forEach{pending->pending.cancelled=true;if(pending.reserved)io.execute{store.outcome(pending.id,"rejected")};pending.done?.invoke("rejected")};if(abandoned.isNotEmpty())notice("Volgende wijzigingen niet verzonden: controleer eerst de onzekere actie in Uitgaand.")}
  if(queue.isEmpty())updateQueues.remove(slot.key)else advanceUpdate(slot.key)
 }
 private var shown=listOf<JSONObject>()
 private var focusId=""
 private val checked=linkedSetOf<String>()
 private var reading=false
 private var query=""
 private var sidebarOn=prefs.getBoolean("sidebar",true)
 private val keys=EmailKeyMap()
 private var swallowUp=-1
 private data class WarningKey(val scope:String,val kind:String,val identity:String)
 private val warnings=linkedMapOf<WarningKey,()->String>()
 private val displayedWarnings=mutableSetOf<WarningKey>()
 private var technicalStatus:()->String={""}
 private val status=TextView(context).apply{visibility=GONE;textSize=11f}
 private fun dp(n:Float)=n*resources.displayMetrics.density
 private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
 private val list=ListView(context).apply{tag="email.messages";divider=null;dividerHeight=0;itemsCanFocus=false;selector=android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)}
 private val mailboxes=ListView(context).apply{tag="email.mailboxes";divider=null;dividerHeight=0;selector=android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)}
 private val header=HeaderRow()
 private val listPane=LinearLayout(context).apply{orientation=VERTICAL}
 private val readerSubject=TextView(context).apply{textSize=18f;setTypeface(typeface,Typeface.BOLD);setTextIsSelectable(true)}
 private val readerMeta=TextView(context).apply{textSize=12f;setTextIsSelectable(true)}
 private val readerBand=LinearLayout(context).apply{orientation=VERTICAL;setPadding(dp(12),dp(8),dp(12),dp(8))}
 private val readerRule=View(context)
 private val detail=TextView(context).apply{textSize=16f;setTextIsSelectable(true);setPadding(dp(12),dp(8),dp(12),dp(8))}
 private val reader=ScrollView(context).apply{isFocusable=true;isFocusableInTouchMode=true}
 private val sidebar=LinearLayout(context).apply{orientation=VERTICAL}
 private val sidebarRule=View(context)
 private var toolbar:CommandToolbar?=null
 private val title=TextView(context).apply{textSize=14f;setSingleLine(true)}
 private fun encode(s:String)=URLEncoder.encode(s,"UTF-8").replace("+","%20")
 private fun base()="/v1/email/accounts/"+encode(account)
 private fun scope()="$boundServer\n$binding\n$account"
 private fun warningId(key:WarningKey)="email:${key.scope}:${key.kind}:${key.identity}"
 private fun showWarning(scoped:String,kind:String,identity:String,text:()->String){val key=WarningKey(scoped,kind,identity);if(warnings[key]?.invoke()!=text()){EpocNotifications.dismiss(context,warningId(key),app="Email");displayedWarnings.remove(key)};warnings[key]=text;renderWarnings()}
 private fun retireWarning(scoped:String,kind:String,identity:String){warnings.remove(WarningKey(scoped,kind,identity));renderWarnings()}
 private fun renderWarnings(){
  status.visibility=GONE
  val visible=warnings
  (displayedWarnings-visible.keys).toList().forEach{EpocNotifications.dismiss(context,warningId(it),app="Email");displayedWarnings.remove(it)}
  visible.forEach{(key,text)->if(displayedWarnings.add(key)){val message=text();EpocNotifications.show(context,message,persistent=key.kind in listOf("action","draft")||message.contains("401")||message.contains("403"),key=warningId(key),app="Email")}}
 }
 private fun notice(source:String,vararg args:Any){technicalStatus={Ui.format(source,*args)};showWarning(scope(),"notice","general"){Ui.format(source,*args)}}
 private fun actionOutcome(scoped:String,id:String,outcome:String,code:String="",failure:String?=null){
  technicalStatus={outcomeLabel(outcome)}
  if(outcome=="accepted")retireWarning(scoped,"action",id)
  else showWarning(scoped,"action",id){if(outcome=="rejected")Ui.format("Actie geweigerd: %1\$s",code)else if(failure!=null)Ui.format("Uitkomst onzeker · %1\$s · controleer Uitgaand; niet opnieuw verstuurd.",Ui.errorText(failure))else Ui.text("Uitkomst onzeker; controleer Uitgaand. Niet opnieuw verstuurd.")}
 }
 private fun noticeCount(kind:String,count:Int,partial:Boolean=false){technicalStatus={Ui.count(kind,count)+(if(partial)Ui.text(" · gedeeltelijk bereik")else "")}}
 private fun normalStatus(source:String,vararg args:Any){technicalStatus={Ui.format(source,*args)}}
 override fun statusText():CharSequence=(if(checked.isNotEmpty())Ui.format("%1\$d geselecteerd",checked.size)+" · " else "")+technicalStatus()
 private fun current()=isAttachedToWindow&&boundServer==transport.url()
 private fun request(path:String,body:JSONObject?=null,onFailure:(()->Unit)?=null,ok:(JSONObject)->Unit){
  if(boundServer!=transport.url()){notice("Server gewijzigd; open Email opnieuw.");return}
  if(!transport.configured()){notice("Stel eerst de server in via Extra → Server instellen.");return}
  val warningScope=if(path.startsWith("/v1/email/accounts/"))scope()else boundServer;val warningPath=path.substringBefore('?')
  val target=if(path.startsWith("/v1/email/accounts/"))path+(if(path.contains("?"))"&"else "?")+"binding="+encode(binding)else path
  transport.request(target,body,{if(current()){retireWarning(warningScope,"request",warningPath);ok(it)}},{if(current()){onFailure?.invoke();val error=it;normalStatus("Offline / fout: %1\$s · lokale inhoud blijft beschikbaar",Ui.errorText(error));showWarning(warningScope,"request",warningPath){Ui.format("Offline / fout: %1\$s · lokale inhoud blijft beschikbaar",Ui.errorText(error))}}})
 }
 override fun onDetachedFromWindow(){super.onDetachedFromWindow();io.execute{store.close()}}
 override fun onAttachedToWindow(){super.onAttachedToWindow();val scope=boundServer;io.execute{val cached=store.cached(scope,"accounts");handler.post{if(current()){cached?.let{applyAccounts(it);if(account.isNotEmpty())loadFolders(false)};refresh()}}}}
 override fun refreshFromLive(resource:String){if(resource in listOf("all","email"))refresh()}
 override fun refreshFromLive(resource:String,connection:String?){if(connection==null||connection==account)refreshFromLive(resource)}
 override fun agentContext():JSONObject {
  val message=selectedMessage?.takeIf{it.optString("id")==selected}?:message(selected)
  val refs=JSONObject().put("binding",binding).put("accountId",account).put("messageId",selected).put("collectionId",collection)
  return JSONObject().put("kind","email.message").put("label",message?.optString("subject")?:"Email").put("refs",refs).put("excerpt",message?.let{plain(it).take(16000)}?:"")
 }
 override fun feedbackContext()=JSONObject().put("account",account).put("collection",collection).put("messageId",selected).put("pageItems",rows.length()).put("status",statusText().toString())

 // ---- keyboard: Gmail single keys while no text field has focus; Ctrl shortcuts stay with EpocActivity ----
 override fun dispatchKeyEvent(e:KeyEvent):Boolean{
  if(e.action==KeyEvent.ACTION_UP&&e.keyCode==swallowUp){swallowUp=-1;return true}
  if(e.action==KeyEvent.ACTION_DOWN&&!e.isCtrlPressed&&!e.isAltPressed&&!e.isMetaPressed&&findFocus() !is EditText){
   if(e.isShiftPressed&&!reading&&(e.keyCode==KeyEvent.KEYCODE_DPAD_UP||e.keyCode==KeyEvent.KEYCODE_DPAD_DOWN)){extend(if(e.keyCode==KeyEvent.KEYCODE_DPAD_DOWN)1 else -1);swallowUp=e.keyCode;return true}
   val sidebarKey=mailboxes.hasFocus()&&e.keyCode in listOf(KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_DPAD_CENTER)
   if(!sidebarKey){val id=keys.resolve(keyChar(e),e.keyCode,reading)
    if(id==EmailKeyMap.PENDING){swallowUp=e.keyCode;return true}
    commands.firstOrNull{it.id==id}?.let{c->if(c.enabled&&c.enabledNow?.invoke()!=false)c.action();swallowUp=e.keyCode;return true}}
  }
  return super.dispatchKeyEvent(e)
 }
 private fun keyChar(e:KeyEvent):Char{val u=e.getUnicodeChar(e.metaState);if(u>0)return u.toChar();val c=e.keyCode;return when{c in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z->((if(e.isShiftPressed)'A' else 'a')+(c-KeyEvent.KEYCODE_A));c==KeyEvent.KEYCODE_STAR->'*';c==KeyEvent.KEYCODE_POUND->'#';c==KeyEvent.KEYCODE_SLASH->if(e.isShiftPressed)'?' else '/';c==KeyEvent.KEYCODE_8&&e.isShiftPressed->'*';c==KeyEvent.KEYCODE_3&&e.isShiftPressed->'#';else->0.toChar()}}

 // ---- selection / focus ----
 private fun message(id:String)=shown.firstOrNull{it.optString("id")==id} ?: (0 until rows.length()).map{rows.getJSONObject(it)}.firstOrNull{it.optString("id")==id}
 private fun focusedId():String=if(reading)selected else focusId.takeIf{f->shown.any{it.optString("id")==f}}?:""
 private fun targets()=EmailFormat.targets(checked,focusedId())
 private fun single()=targets().size==1
 private fun allFlagged()=targets().let{t->t.isNotEmpty()&&t.all{message(it)?.optBoolean("isFlagged")==true}}
 private fun focusIndex()=shown.indexOfFirst{it.optString("id")==focusedId()}
 private fun moveFocus(at:Int){val next=shown.getOrNull(at)?:return;focusId=next.optString("id");list.setSelection(at);renderRows()}
 private fun step(delta:Int){val at=focusIndex();val next=if(at<0)(if(delta>0)0 else shown.size-1)else (at+delta).coerceIn(0,shown.size-1);if(reading){if(next!=at)shown.getOrNull(next)?.let{open(it)}}else moveFocus(next)}
 private fun toggleChecked(){val id=focusedId();if(id.isEmpty())return;if(!checked.remove(id))checked.add(id);renderRows()}
 private fun extend(delta:Int){val at=focusIndex();if(at<0){moveFocus(0);return};checked.add(shown[at].optString("id"));val next=(at+delta).coerceIn(0,shown.size-1);checked.add(shown[next].optString("id"));moveFocus(next)}
 private fun renderRows(){messageAdapter.notifyDataSetChanged();toolbar?.let{NativeToolbar.refresh(it)}}
 private fun applyMode(){listPane.visibility=if(reading)GONE else VISIBLE;reader.visibility=if(reading)VISIBLE else GONE;sidebar.visibility=if(sidebarOn&&!reading)VISIBLE else GONE;sidebarRule.visibility=sidebar.visibility;toolbar?.let{NativeToolbar.refresh(it)}}
 private fun back(){if(!reading)return;reading=false;focusId=selected;applyMode();renderRows();list.requestFocus();focusIndex().takeIf{it>=0}?.let{list.setSelection(it)}}
 fun folders(){sidebarOn=!sidebarOn;prefs.edit().putBoolean("sidebar",sidebarOn).apply();if(sidebarOn&&reading)back();applyMode();if(sidebarOn){if(account.isEmpty())accounts()else if(folderRows.length()==0)loadFolders(false);mailboxes.requestFocus()}else list.requestFocus()}
 private fun role(r:String)=(0 until folderRows.length()).map{folderRows.getJSONObject(it)}.firstOrNull{it.optString("role")==r}?.optString("id")?:""
 private fun archiveId()=role("archive")
 private fun goTo(r:String){val id=role(r);if(id.isEmpty())notice("Map niet gevonden")else selectFolder(id)}

 fun refresh(){normalStatus("Accounts synchroniseren…");request("/v1/email/accounts"){data->io.execute{store.cache(boundServer,"accounts",data)};applyAccounts(data);if(account.isNotEmpty())loadFolders(false)else normalStatus("Geen Email v1-account beschikbaar in Switchboard")}}
 private fun changeAccount(next:String,nextBinding:String=binding){if(next==account&&nextBinding==binding)return;account=next;binding=nextBinding;generation++;pageLoading=false;collection="";selected="";focusId="";checked.clear();reading=false;cursor="";rows=JSONArray();folderRows=JSONArray();clearReader();applyMode();render();prefs.edit().putString("account:$boundServer",account).apply()}
 private fun applyAccounts(data:JSONObject){accountRows=data.optJSONArray("connections")?:JSONArray();val next=if((0 until accountRows.length()).any{accountRows.getJSONObject(it).optString("id")==account})account else accountRows.optJSONObject(0)?.optString("id")?:"";changeAccount(next,data.optString("binding"));selectOperations();title.text=EmailFormat.accountName(accountRow()).ifEmpty{"Email"};NativeToolbar.refresh(sidebar)}

 private fun selectOperations(){operations=(0 until accountRows.length()).map{accountRows.getJSONObject(it)}.firstOrNull{it.optString("id")==account}?.optJSONArray("operations")?.let{a->(0 until a.length()).map{a.getString(it)}.toSet()}?:emptySet();toolbar?.let{NativeToolbar.refresh(it)}}
 fun accounts(){if(accountRows.length()==0){refresh();return};val choices=(0 until accountRows.length()).map{JSONObject(accountRows.getJSONObject(it).toString())};val bound=binding;EpocDialogBuilder(context).titleUi("Email · Account").setItems(choices.map{EmailFormat.accountName(it)}.toTypedArray()){_,i->val next=choices[i].getString("id");if(binding!=bound||(0 until accountRows.length()).none{accountRows.getJSONObject(it).optString("id")==next}){notice("Accountlijst gewijzigd; kies het account opnieuw.");return@setItems};changeAccount(next);selectOperations();applyAccounts(JSONObject().put("binding",binding).put("connections",accountRows));loadFolders(false)}.negativeUi("Sluiten",null).showUi()}

 private fun savedFolder(cachedScope:String)=prefs.getString("folder:"+cachedScope,"")?.takeIf{saved->(0 until folderRows.length()).any{folderRows.getJSONObject(it).optString("id")==saved}}?:inbox()
 private fun loadFolders(choose:Boolean){
  val id=account;val path=base()+"/mailboxes";val cachedScope=scope()
  io.execute{val data=store.cached(cachedScope,"folders");handler.post{if(current()&&cachedScope==scope()&&id==account&&folderRows.length()==0&&data!=null){folderRows=data.optJSONArray("items")?:JSONArray();if(collection.isEmpty())collection=savedFolder(cachedScope);renderSidebar();load(false,false)}}}
  val combined=linkedMapOf<String,JSONObject>();val seen=mutableSetOf<String>()
  fun fetch(next:String?){request(path+(next?.let{"?cursor="+encode(it)}?:"")){data->
   if(id!=account)return@request
   val page=data.optJSONArray("items")?:JSONArray();for(i in 0 until page.length()){val row=page.getJSONObject(i);combined[row.getString("id")]=row}
   val cursor=data.optString("nextCursor")
   if(cursor.isNotEmpty()&&seen.add(cursor)&&seen.size<100){fetch(cursor);return@request}
   folderRows=JSONArray(combined.values.toList());val cached=JSONObject(data.toString()).put("items",folderRows);cached.remove("nextCursor");io.execute{store.cache(cachedScope,"folders",cached)}
   if(collection.isEmpty())collection=savedFolder(cachedScope);renderSidebar()
   if(choose||collection.isEmpty()){if(!sidebarOn)folders()else mailboxes.requestFocus()}else load(false,true)
   if(cursor.isNotEmpty())notice("Mappenlijst gedeeltelijk: ongeldige of te lange paginering")
  }}
  fetch(null)
 }

 private fun inbox():String=role("inbox")
 private fun selectFolder(next:String){val scoped=scope();if((0 until folderRows.length()).none{folderRows.getJSONObject(it).optString("id")==next}){notice("Mappenlijst gewijzigd; kies de map opnieuw.");return};collection=next;prefs.edit().putString("folder:"+scoped,next).apply();selected="";focusId="";checked.clear();reading=false;cursor="";rows=JSONArray();clearReader();applyMode();render();load(false,true)}

 private fun load(more:Boolean,network:Boolean){
  val next=if(more)cursor else "";if(more&&(pageLoading||next.isEmpty())){if(pageLoading)normalStatus("Wacht op de huidige pagina")else notice("Geen oudere pagina beschikbaar");return}
  val id=account;val folder=collection;val cachedScope=scope();val stamp=++generation;val key="page:$folder";var networkApplied=false
  val acceptedAtRequest=optimisticArchives.filter{(k,v)->k.scope==cachedScope&&k.folder==folder&&v.accepted}.toMap()
  val restoresAtRequest=restoreArchives.filterKeys{it.scope==cachedScope&&it.folder==folder}.toMap()
  val fieldsAtRequest=optimisticFields.filter{(k,v)->k.scope==cachedScope&&v.isNotEmpty()&&v.all{it.accepted}}.mapValues{it.value.toList()}
  if(!network){io.execute{val data=store.cached(cachedScope,key);handler.post{if(current()&&stamp==generation&&data!=null){rows=data.optJSONArray("items")?:JSONArray();cursor=data.optString("nextCursor");render();noticeCount("email_cached",rows.length())}}};return}
  if(!more)io.execute{val data=store.cached(cachedScope,key);handler.post{if(current()&&stamp==generation&&!networkApplied&&data!=null){rows=data.optJSONArray("items")?:JSONArray();cursor=data.optString("nextCursor");render()}}}
  pageLoading=true
  val path=base()+"/messages?"+(if(folder.isNotEmpty())"collectionId="+encode(folder)+"&" else "")+(if(next.isNotEmpty())"cursor="+encode(next)else "")
  request(path,onFailure={if(stamp==generation)pageLoading=false}){data->if(stamp!=generation||id!=account||folder!=collection)return@request;networkApplied=true;pageLoading=false;val combined=linkedMapOf<String,JSONObject>();if(more)for(i in 0 until rows.length())combined[rows.getJSONObject(i).getString("id")]=rows.getJSONObject(i);val incoming=data.optJSONArray("items")?:JSONArray();for(i in 0 until incoming.length())combined[incoming.getJSONObject(i).getString("id")]=incoming.getJSONObject(i);rows=JSONArray(combined.values.toList());fieldsAtRequest.forEach{(k,v)->val row=combined[k.id];val current=optimisticFields[k];if(row!=null&&row.has(k.field)&&row.optBoolean(k.field)==v.last().value&&current!=null&&current.size==v.size&&current.indices.all{current[it]===v[it]})optimisticFields.remove(k)};if(!more){val ids=combined.keys;acceptedAtRequest.forEach{(k,v)->if(k.id !in ids&&data.optJSONObject("coverage")?.optBoolean("complete")==true&&data.optString("nextCursor").isEmpty()&&optimisticArchives[k]===v)optimisticArchives.remove(k)};restoresAtRequest.forEach{(k,v)->if(restoreArchives[k]===v)restoreArchives.remove(k)}};cursor=data.optString("nextCursor");val cached=JSONObject(data.toString()).put("items",rows);io.execute{store.cache(cachedScope,key,cached)};render();noticeCount("email_synced",rows.length(),data.optJSONObject("coverage")?.optBoolean("complete")==false)}
 }
 fun older(){load(true,true)}
 private fun matches(m:JSONObject)=query.isEmpty()||listOf(m.optString("subject"),addresses(m.optJSONArray("from")),preview(m)).any{it.contains(query,true)}
 private fun render(){
  renderWarnings()
  val scoped=scope();val folder=collection
  restoreArchives.filterKeys{it.scope==scoped&&it.folder==folder}.forEach{(key,entry)->
   val existing=(0 until rows.length()).map{rows.getJSONObject(it)}.toMutableList()
   if(existing.none{it.optString("id")==key.id}){existing.add(entry.position.coerceIn(0,existing.size),entry.row);rows=JSONArray(existing)}
  }
  shown=(0 until rows.length()).map{index->val row=rows.getJSONObject(index);val edits=optimisticFields.filterKeys{it.scope==scoped&&it.id==row.optString("id")};if(edits.isEmpty())row else JSONObject(row.toString()).also{copy->edits.forEach{(key,value)->copy.put(key.field,value.last().value)}}}.filter{matches(it)&&!optimisticArchives.containsKey(ArchiveKey(scoped,folder,it.optString("id")))}
  val ids=shown.map{it.optString("id")}.toSet();checked.retainAll(ids)
  renderRows();renderSidebar()
 }
 private fun renderSidebar(){mailboxSnapshot=(0 until folderRows.length()).map{folderRows.getJSONObject(it)};mailboxAdapter.notifyDataSetChanged();NativeToolbar.refresh(sidebar)}
 private fun addresses(a:JSONArray?):String=if(a==null)""else (0 until a.length()).joinToString(", "){a.getJSONObject(it).let{it.optString("name").ifBlank{it.optString("address")}}}
 private fun preview(m:JSONObject):String=m.optString("preview").ifBlank{m.optString("snippet")}.ifBlank{if(m.isNull("text"))"" else m.optString("text").take(160)}.replace(Regex("\\s+")," ").trim()
 private fun plain(m:JSONObject):String{if(!m.isNull("text"))return m.optString("text");if(m.isNull("html"))return Ui.text("Inhoud niet beschikbaar");val html=m.optString("html").replace(Regex("<(script|style)\\b[^>]*>.*?</\\1\\s*>",setOf(RegexOption.IGNORE_CASE,RegexOption.DOT_MATCHES_ALL)),"");return Html.fromHtml(html,Html.FROM_HTML_MODE_LEGACY).toString()}
 private fun clearReader(){listOf(readerSubject,readerMeta,detail).forEach{Ui.unwatch(it,"text");it.text=""};selectedMessage=null}
 private fun showMessage(m:JSONObject){selectedMessage=JSONObject(m.toString());readerSubject.textUi{m.optString("subject").ifBlank{Ui.text("(geen onderwerp)")}};readerMeta.textUi{Ui.format("Van: %1\$s",addresses(m.optJSONArray("from")))+"\n"+Ui.format("Aan: %1\$s",addresses(m.optJSONArray("to")))+"\n"+Ui.timestamp(m.optString("receivedAt",m.optString("sentAt")))};readerMeta.setTextColor(UiStyle.current().muted);detail.textUi{plain(m)}}
 private fun open(m:JSONObject){selected=m.getString("id");focusId=selected;reading=true;applyMode();reader.scrollTo(0,0);reader.requestFocus();val id=selected;val cachedScope=scope();showMessage(m);io.execute{val saved=store.cached(cachedScope,"message:$id");handler.post{if(current()&&cachedScope==scope()&&selected==id&&saved!=null)showMessage(saved)}};request(base()+"/messages/"+encode(id)){data->io.execute{store.cache(cachedScope,"message:$id",data)};if(cachedScope==scope()&&id==selected){showMessage(data);if(data.optBoolean("isRead")==false&&UPDATE in operations)write(UPDATE,JSONObject().put("id",id).put("changes",JSONObject().put("isRead",true)))}}}

 // ---- actions: every message is its own write() with its own opId and outbox receipt ----
 private fun batch(label:String,operation:String,ids:List<String>,args:(String)->JSONObject){
  if(ids.isEmpty()){notice("Selecteer eerst een bericht");return};if(operation !in operations){notice("Deze actie is niet toegestaan voor dit account");return}
  val outcomes=mutableListOf<String>();val batchScope=scope();val batchFolder=collection;val bodies=ids.associateWith{args(it)}
  val edits=mutableMapOf<String,List<Pair<FieldKey,FieldEdit>>>()
  if(operation==UPDATE)ids.forEach{id->val changes=bodies.getValue(id).optJSONObject("changes");val fields=listOf("isRead","isFlagged").filter{changes?.opt(it) is Boolean};edits[id]=fields.map{field->val key=FieldKey(batchScope,id,field);val edit=FieldEdit(changes!!.getBoolean(field));optimisticFields.getOrPut(key){mutableListOf()}.add(edit);key to edit}}
  checked.clear();if(edits.isNotEmpty())render()else renderRows()
  ids.forEach{id->write(operation,bodies.getValue(id),reload=false){o->
   edits[id]?.forEach{(key,edit)->val history=optimisticFields[key];if(history!=null&&edit in history){if(o=="accepted")edit.accepted=true else history.remove(edit);if(history.isEmpty())optimisticFields.remove(key)}}
   if(batchScope==scope()&&edits.isNotEmpty())render()
   outcomes+=o;if(outcomes.size==ids.size&&batchScope==scope()&&batchFolder==collection){summary(label,outcomes);if("accepted" in outcomes||edits.isNotEmpty())load(false,true)}
  }}
 }
 private fun summary(label:String,outcomes:List<String>){val text=Ui.text(label)+": "+outcomes.groupingBy{it}.eachCount().entries.joinToString(" · "){"${it.value} "+outcomeLabel(it.key).lowercase(Ui.locale())};technicalStatus={text}}
 private fun archive(){
  val to=archiveId();if(to.isEmpty()){notice("Geen archiefmap voor dit account");return}
  val folder=collection;val all=targets();val args=all.associateWith{EmailFormat.archiveArgs(it,to,inbox(),folder,message(it))};val ids=all.filter{args[it]!=null}
  if(ids.isEmpty()){if(all.isEmpty())notice("Selecteer eerst een bericht");return}
  removeOptimistically("Archiveren",MOVE,ids,ids.associateWith{args.getValue(it)!!})
 }
 private fun removeOptimistically(label:String,operation:String,ids:List<String>,args:Map<String,JSONObject>){
  if(ids.isEmpty()){notice("Selecteer eerst een bericht");return};if(operation !in operations){notice("Deze actie is niet toegestaan voor dit account");return}
  val folder=collection;val scoped=scope();val focus=focusIndex().coerceAtLeast(0);if(reading&&ids.contains(selected))back()
  ids.forEach{id->val index=(0 until rows.length()).firstOrNull{rows.getJSONObject(it).optString("id")==id}?:return@forEach;val key=ArchiveKey(scoped,folder,id);restoreArchives.remove(key);optimisticArchives[key]=ArchiveEntry(JSONObject(rows.getJSONObject(index).toString()),index)}
  checked.clear();render();focusId=shown.getOrNull(focus.coerceAtMost(shown.lastIndex))?.optString("id")?:"";if(focusId.isNotEmpty())list.setSelection(focus.coerceAtMost(shown.lastIndex));renderRows()
  val outcomes=mutableListOf<String>()
  ids.forEach{id->val key=ArchiveKey(scoped,folder,id);write(operation,args.getValue(id),reload=false){outcome->
   val entry=optimisticArchives[key];if(outcome=="accepted")entry?.accepted=true else if(entry!=null){optimisticArchives.remove(key);restoreArchives[key]=entry}
   if(scoped==scope()&&folder==collection){render();if(focusId.isEmpty()&&shown.isNotEmpty()){focusId=shown[0].optString("id");list.setSelection(0);renderRows()}}
   outcomes+=outcome;if(outcomes.size==ids.size&&scoped==scope()&&folder==collection){summary(label,outcomes);if("accepted" in outcomes)load(false,true)}
  }}
 }
 private fun trash(){val ids=targets();removeOptimistically("Verwijderen",TRASH,ids,ids.associateWith{JSONObject().put("id",it)})}
 private fun flag(){val next=!allFlagged();batch(if(next)"Markeren ★" else "Markering verwijderen",UPDATE,targets()){JSONObject().put("id",it).put("changes",JSONObject().put("isFlagged",next))}}
 private fun setRead(value:Boolean){batch(if(value)"Markeer als gelezen" else "Markeer als ongelezen",UPDATE,targets()){JSONObject().put("id",it).put("changes",JSONObject().put("isRead",value))}}
 fun toggleRead(){val ids=targets();if(ids.isEmpty())return;setRead(!ids.all{message(it)?.optBoolean("isRead",true)==true})}
 private fun move(){val ids=targets();val from=collection;val choices=(0 until folderRows.length()).map{folderRows.getJSONObject(it)}.filter{EmailFormat.moveTarget(it,from)}.map{JSONObject(it.toString())};if(ids.isEmpty()||choices.isEmpty())return;val scoped=scope();EpocDialogBuilder(context).titleUi("Verplaatsen naar map").setItems(choices.map{it.optString("name")}.toTypedArray()){_,i->if(scoped!=scope()){notice("Mappenlijst gewijzigd; kies de map opnieuw.");return@setItems};val to=choices[i].getString("id");removeOptimistically("Verplaatsen naar map",MOVE,ids,ids.associateWith{EmailFormat.moveArgs(it,to,from,message(it))})}.negativeUi("Sluiten",null).showUi()}
 private fun search(){val field=EditText(context).apply{UiStyle.bindText(this);hintUi("Onderwerp, afzender of tekst");descriptionUi("Zoeken");setSingleLine(true);setText(query);setSelection(text.length)};val d=EpocDialogBuilder(context).titleUi("Zoeken in deze map").setView(field).negativeUi("Wissen"){_,_->query="";render()}.positiveUi("Zoeken"){_,_->query=field.text.toString().trim();render();if(query.isNotEmpty())normalStatus("Filter: %1\$s · %2\$d",query,shown.size)}.createUi();d.showUi();field.requestFocus()}
 private fun help(){EpocDialogBuilder(context).titleUi("Email · sneltoetsen").messageUi{EmailKeyMap.shortcuts.joinToString("\n"){it.first+"  "+Ui.text(it.second)}}.positiveUi("Sluiten",null).showUi()}
 private fun write(operation:String,args:JSONObject,draftKey:String?=null,draftValue:JSONObject?=null,reload:Boolean=true,done:((String)->Unit)?=null){
  if(operation !in operations){notice("Deze actie is niet toegestaan voor dit account");done?.invoke("rejected");return}
  val scoped=scope();val id=java.util.UUID.randomUUID().toString();val body=JSONObject().put("opId",id).put("operation",operation).put("arguments",args).put("binding",binding);if(draftKey!=null)body.put("draftId",draftKey).put("draft",draftValue);val path=base()+"/actions"
  val slot=if(operation==UPDATE&&args.optString("id").isNotEmpty())UpdateSlot(scoped to args.getString("id"),id,done).also{updateQueues.getOrPut(it.key){ArrayDeque()}.addLast(it)}else null
  fun complete(outcome:String){done?.invoke(outcome);if(slot!=null)finishUpdate(slot,outcome)}
  fun ready(action:()->Unit){if(slot==null){action();return};if(slot.cancelled)return;slot.ready=action;advanceUpdate(slot.key)}
  io.execute{try{
   if(draftKey!=null&&store.blockedDraft(scoped,draftKey,draftValue?.optString("version")?:"")){handler.post{showWarning(scoped,"draft",draftKey){Ui.text("Dit concept heeft al een onzekere verzendactie. Controleer eerst Uitgaand; niet opnieuw verstuurd.")};complete("uncertain")};return@execute}
   store.reserve(scoped,body);handler.post{
    if(slot?.cancelled==true){io.execute{store.outcome(id,"rejected")};return@post};if(slot!=null)slot.reserved=true
    ready{
     if(boundServer!=transport.url()){io.execute{store.outcome(id,"rejected")};notice("Server gewijzigd; actie niet verzonden");complete("rejected")}
     else transport.request(path,body,{result->val outcome=result.optString("status","uncertain");io.execute{store.outcome(id,outcome);if(outcome=="accepted"&&draftKey!=null&&!store.uncertainDraft(scoped,draftKey))handler.post{retireWarning(scoped,"draft",draftKey)}};if(scoped==scope()){actionOutcome(scoped,id,outcome,result.optString("code"));if(outcome=="accepted"&&reload)load(false,true)};complete(outcome)},{actionOutcome(scoped,id,"uncertain",failure=it);complete("uncertain")})
    }
   }
  }catch(e:Exception){handler.post{if(slot?.cancelled!=true)ready{notice("Lokaal bewaren mislukt; niet verzonden: %1\$s",e.message?:"");complete("rejected")}}}}
 }
 fun compose(reply:Boolean=false,all:Boolean=false,forward:Boolean=false){
  if(account.isEmpty()){accounts();return};val operation=if(forward)FORWARD else if(reply)REPLY else SEND;if(operation !in operations){notice("Versturen is niet toegestaan voor dit account");return};val target=focusedId();if((reply||forward)&&target.isEmpty()){notice("Selecteer eerst een bericht");return}
  val scoped=scope();val replyId=if(reply||forward)target else "";val key=if(forward)"forward:$replyId" else if(reply)(if(all)"replyAll:" else "reply:")+replyId else "new";io.execute{val saved=store.draft(scoped,key);handler.post{if(!current()||scoped!=scope())return@post
   var version=saved?.optString("version")?.takeIf{it.isNotEmpty()}?:java.util.UUID.randomUUID().toString();val panel=LinearLayout(context).apply{orientation=VERTICAL};val from=accountLabel();panel.addView(TextView(context).apply{tag="email.compose.from";textSize=12f;textUi{Ui.text("Van")+": "+from}},LayoutParams(-1,-2));fun field(label:String,value:String,multi:Boolean=false)=EditText(context).apply{UiStyle.bindText(this);hintUi(label);descriptionUi(label);setText(value);isSingleLine=!multi;panel.addView(this,LayoutParams(-1,if(multi)160 else -2))}
   val to=field("Aan (komma-gescheiden)",saved?.optString("to")?:"");val subject=field("Onderwerp",saved?.optString("subject")?:"");if(reply){to.visibility=GONE};if(reply||forward)subject.visibility=GONE;val text=field("Bericht",saved?.optString("text")?:"",true)
   fun draft()=JSONObject().put("version",version).put("to",to.text.toString()).put("subject",subject.text.toString()).put("text",text.text.toString())
   val save=Runnable{val data=draft();io.execute{store.draft(scoped,key,data)}};val watcher=object:TextWatcher{override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){};override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){version=java.util.UUID.randomUUID().toString();handler.removeCallbacks(save);handler.postDelayed(save,300)};override fun afterTextChanged(e:Editable?) {}};listOf(to,subject,text).forEach{it.addTextChangedListener(watcher)}
   val heading=if(forward)"Doorsturen · Ctrl+Enter verstuurt" else if(all)"Allen beantwoorden · Ctrl+Enter verstuurt" else if(reply)"Beantwoorden · Ctrl+Enter verstuurt" else "Nieuw bericht · Ctrl+Enter verstuurt"
   val dialog=EpocDialogBuilder(context).titleUi(heading).setView(panel).negativeUi("Bewaar concept (Esc)",null).positiveUi("Versturen",null).createUi()
   dialog.setOnDismissListener{handler.removeCallbacks(save);save.run()};dialog.setOnShowListener{dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{if(scoped!=scope()||boundServer!=transport.url()){notice("Account/server gewijzigd; concept bewaard");dialog.dismiss();return@setOnClickListener};val data=draft();val args=JSONObject().put("text",text.text.toString());if(reply){args.put("id",replyId);if(all)args.put("replyAll",true)}else{val recipients=to.text.toString().split(',',';').map{it.trim()}.filter{it.isNotEmpty()};if(recipients.isEmpty()||recipients.any{!android.util.Patterns.EMAIL_ADDRESS.matcher(it).matches()}){to.errorUi("Vul geldige e-mailadressen in");return@setOnClickListener};args.put("to",JSONArray(recipients.map{JSONObject().put("address",it)}));if(forward)args.put("id",replyId)else args.put("subject",subject.text.toString())};dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled=false;listOf(to,subject,text).forEach{it.isEnabled=false};save.run();write(operation,args,key,data){outcome->if(outcome=="accepted"){dialog.setOnDismissListener(null);handler.removeCallbacks(save);io.execute{store.clearDraft(scoped,key,data)}};dialog.dismiss()}}};AgentPopupContext.bind(dialog){agentContext().put("kind",if(reply||forward)"email.reply-draft"else"email.draft").put("label",if(forward)Ui.text("Doorsturen")else if(reply)Ui.text("Beantwoorden")else subject.text.toString().ifBlank{Ui.text("Nieuw bericht")}).put("excerpt",boundedAgentText(text.text.toString())).put("localState",JSONObject().put("draftId",key).put("revision",version).put("selectionStart",text.selectionStart.coerceAtLeast(0)).put("selectionEnd",text.selectionEnd.coerceAtLeast(0)))};dialog.showUi();if(reply)text.requestFocus()else to.requestFocus()
  }}
 }
 private fun outcomeLabel(value:String)=Ui.text(when(value){"accepted"->"Actie geaccepteerd";"rejected"->"Niet uitgevoerd";"uncertain"->"Uitkomst onzeker";else->value})
 private fun operationLabel(value:String)=Ui.text(when(value){SEND->"Nieuw bericht";REPLY->"Beantwoorden";UPDATE->"Gelezen / ongelezen";FORWARD->"Doorsturen";MOVE->"Verplaatsen naar map";TRASH->"Verwijderen";else->value})
 fun outbox(){val scoped=scope();io.execute{val rows=store.outbox(scoped);handler.post{if(!current()||scoped!=scope())return@post;val shown=accountLabel();EpocDialogBuilder(context).titleUi{Ui.text("Uitgaand · geen automatische herverzending")+" · "+shown}.itemsUi({rows.map{outcomeLabel(it.optString("status"))+" · "+operationLabel(it.getJSONObject("body").optString("operation"))}.toTypedArray()}){_,i->val row=rows[i];request(base()+"/actions/"+encode(row.getString("id"))){data->io.execute{store.outcome(row.getString("id"),data.optString("status","uncertain"));val body=row.getJSONObject("body");if(data.optString("status")=="accepted"&&body.has("draftId")&&body.optJSONObject("draft")!=null)store.clearDraft(scoped,body.getString("draftId"),body.getJSONObject("draft"));if(data.optString("status")=="accepted"&&body.has("draftId")&&!store.uncertainDraft(scoped,body.getString("draftId")))handler.post{retireWarning(scoped,"draft",body.getString("draftId"))}};actionOutcome(scoped,row.getString("id"),data.optString("status","uncertain"),data.optString("code"))}}.negativeUi("Sluiten",null).showUi()}}}

 // ---- canvas rows: ☐ · ★ · From (25%) · Subject — preview (flex, muted) · date ----
 private val fill=Paint(Paint.ANTI_ALIAS_FLAG)
 private val stroke=Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.STROKE;strokeWidth=maxOf(1f,resources.displayMetrics.density);strokeJoin=Paint.Join.ROUND;strokeCap=Paint.Cap.ROUND}
 private val ink=TextPaint(Paint.ANTI_ALIAS_FLAG)
 private fun sp(n:Float)=n*resources.displayMetrics.scaledDensity
 private fun text(c:Canvas,value:String,x:Float,width:Float,baseline:Float,size:Float,color:Int,bold:Boolean=false,right:Boolean=false){if(width<=0)return;ink.textSize=sp(size);ink.color=color;ink.typeface=if(bold)Typeface.DEFAULT_BOLD else Typeface.DEFAULT;val shown=TextUtils.ellipsize(value,ink,width,TextUtils.TruncateAt.END).toString();c.drawText(shown,if(right)x+width-ink.measureText(shown)else x,baseline,ink)}
 private fun star(c:Canvas,cx:Float,cy:Float,r:Float,filled:Boolean,color:Int){val p=Path();for(i in 0 until 10){val a=Math.PI/2+i*Math.PI/5;val rr=if(i%2==0)r else r*.45f;val x=cx+(rr*Math.cos(a)).toFloat();val y=cy-(rr*Math.sin(a)).toFloat();if(i==0)p.moveTo(x,y)else p.lineTo(x,y)};p.close();if(filled){fill.color=color;c.drawPath(p,fill)}else{stroke.color=color;c.drawPath(p,stroke)}}
 private fun columns(width:Float)=floatArrayOf(dp(8f),dp(30f),dp(52f),dp(52f)+width*.25f,width-dp(76f))
 private inner class HeaderRow:View(context){
  override fun onDraw(c:Canvas){val t=UiStyle.current();c.drawColor(t.surface);val col=columns(width.toFloat());val base=height/2f+sp(11f)*.35f;stroke.color=t.muted;val box=dp(10f);c.drawRect(col[0],height/2f-box/2,col[0]+box,height/2f+box/2,stroke);star(c,col[1]+dp(6f),height/2f,dp(5f),false,t.muted);text(c,Ui.text("Van"),col[2],col[3]-col[2]-dp(8f),base,11f,t.muted);text(c,Ui.text("Onderwerp"),col[3],col[4]-col[3]-dp(8f),base,11f,t.muted);text(c,Ui.text("Datum"),col[4],dp(68f),base,11f,t.muted,right=true);fill.color=t.border;c.drawRect(0f,height-dp(1f),width.toFloat(),height.toFloat(),fill)}
 }
 private inner class MessageRow:View(context){
  var m=JSONObject()
  override fun onMeasure(w:Int,h:Int)=setMeasuredDimension(MeasureSpec.getSize(w),dp(32))
  override fun onDraw(c:Canvas){
   val t=UiStyle.current();val id=m.optString("id");val isChecked=id in checked;val focused=id==focusedId();val unread=!m.optBoolean("isRead",true);val w=width.toFloat();val h=height.toFloat();val col=columns(w)
   c.drawColor(if(isChecked||focused)t.selection else t.paper);val fg=if(isChecked||focused)t.selectionInk else t.ink
   if(focused){fill.color=t.ink;c.drawRect(0f,0f,dp(2f),h,fill)}
   stroke.color=fg;val box=dp(12f);val top=h/2-box/2;c.drawRect(col[0],top,col[0]+box,top+box,stroke);if(isChecked){c.drawLine(col[0]+box*.2f,top+box*.55f,col[0]+box*.42f,top+box*.78f,stroke);c.drawLine(col[0]+box*.42f,top+box*.78f,col[0]+box*.82f,top+box*.24f,stroke)}
   val flagged=m.optBoolean("isFlagged");star(c,col[1]+dp(6f),h/2,dp(6f),flagged,if(flagged)fg else t.muted)
   if(unread){fill.color=fg;c.drawCircle(col[2]-dp(5f),h/2,dp(2.5f),fill)}
   val base=h/2+sp(13f)*.35f
   text(c,addresses(m.optJSONArray("from")).ifBlank{Ui.text("(onbekend)")},col[2],col[3]-col[2]-dp(8f),base,13f,fg,unread)
   val subject=m.optString("subject").ifBlank{Ui.text("(geen onderwerp)")};ink.textSize=sp(13f);ink.typeface=if(unread)Typeface.DEFAULT_BOLD else Typeface.DEFAULT;val room=col[4]-col[3]-dp(8f);val subjectWidth=minOf(ink.measureText(subject),room)
   text(c,subject,col[3],room,base,13f,fg,unread);val snippet=preview(m);if(snippet.isNotEmpty()&&room-subjectWidth>dp(24f))text(c,"  "+snippet,col[3]+subjectWidth,room-subjectWidth,base,12f,t.muted)
   text(c,EmailFormat.shortDate(m.optString("receivedAt",m.optString("sentAt")),java.time.ZonedDateTime.now(),Ui.locale()),col[4],dp(68f),base,12f,if(unread)fg else t.muted,unread,right=true)
   fill.color=t.border;fill.alpha=255;c.drawRect(0f,h-maxOf(1f,dp(.5f)),w,h,fill);fill.alpha=255
  }
 }
 private val messageAdapter=object:BaseAdapter(){
  override fun getCount()=shown.size
  override fun getItem(position:Int):Any=shown[position].let{m->m.optString("subject",Ui.text("(geen onderwerp)"))+"\n"+addresses(m.optJSONArray("from"))}
  override fun getItemId(position:Int)=position.toLong()
  override fun getView(position:Int,convertView:View?,parent:ViewGroup):View=((convertView as? MessageRow)?:MessageRow()).also{it.m=shown[position];it.contentDescription=getItem(position).toString();it.invalidate()}
 }
 // ---- mailbox sidebar: role icon · name · unread count ----
 private var mailboxSnapshot=listOf<JSONObject>()
 private fun roleIcon(c:Canvas,r:String,x:Float,cy:Float,color:Int){val s=dp(14f);val y=cy-s/2;stroke.color=color;when(r){
  "inbox"->{val p=Path().apply{moveTo(x,y+s*.55f);lineTo(x+s*.3f,y+s*.55f);lineTo(x+s*.38f,y+s*.72f);lineTo(x+s*.62f,y+s*.72f);lineTo(x+s*.7f,y+s*.55f);lineTo(x+s,y+s*.55f)};c.drawPath(p,stroke);c.drawRect(x,y+s*.15f,x+s,y+s*.95f,stroke)}
  "archive"->{c.drawRect(x,y+s*.1f,x+s,y+s*.35f,stroke);c.drawRect(x+s*.08f,y+s*.35f,x+s*.92f,y+s*.95f,stroke);c.drawLine(x+s*.38f,y+s*.55f,x+s*.62f,y+s*.55f,stroke)}
  "sent"->{val p=Path().apply{moveTo(x,y+s*.45f);lineTo(x+s,y+s*.1f);lineTo(x+s*.65f,y+s*.95f);lineTo(x+s*.45f,y+s*.6f);close()};c.drawPath(p,stroke);c.drawLine(x+s*.45f,y+s*.6f,x+s,y+s*.1f,stroke)}
  "trash"->{c.drawLine(x,y+s*.2f,x+s,y+s*.2f,stroke);c.drawLine(x+s*.38f,y+s*.05f,x+s*.62f,y+s*.05f,stroke);val p=Path().apply{moveTo(x+s*.12f,y+s*.2f);lineTo(x+s*.2f,y+s*.95f);lineTo(x+s*.8f,y+s*.95f);lineTo(x+s*.88f,y+s*.2f)};c.drawPath(p,stroke)}
  "drafts"->{c.drawLine(x+s*.15f,y+s*.85f,x+s*.85f,y+s*.15f,stroke);c.drawLine(x+s*.05f,y+s*.95f,x+s*.15f,y+s*.85f,stroke)}
  else->{val p=Path().apply{moveTo(x,y+s*.2f);lineTo(x+s*.38f,y+s*.2f);lineTo(x+s*.5f,y+s*.35f);lineTo(x+s,y+s*.35f);lineTo(x+s,y+s*.9f);lineTo(x,y+s*.9f);close()};c.drawPath(p,stroke)}
 }}
 private inner class MailboxRow:View(context){
  var m=JSONObject()
  override fun onMeasure(w:Int,h:Int)=setMeasuredDimension(MeasureSpec.getSize(w),dp(32))
  override fun onDraw(c:Canvas){val t=UiStyle.current();val active=m.optString("id")==collection;c.drawColor(if(active)t.selection else t.paper);val fg=if(active)t.selectionInk else t.ink;val h=height.toFloat();val count=EmailFormat.unread(m)
   roleIcon(c,m.optString("role"),dp(10f),h/2,fg);val base=h/2+sp(13f)*.35f;val countText=if(count>0)count.toString()else "";ink.textSize=sp(12f);val countWidth=if(countText.isEmpty())0f else ink.measureText(countText)+dp(8f)
   text(c,m.optString("name"),dp(32f),width-dp(40f)-countWidth,base,13f,fg,count>0);if(countText.isNotEmpty())text(c,countText,width-dp(8f)-countWidth,countWidth,base,12f,fg,true,right=true)}
 }
 private val mailboxAdapter=object:BaseAdapter(){
  override fun getCount()=mailboxSnapshot.size
  override fun getItem(position:Int):Any=mailboxSnapshot[position].optString("name")
  override fun getItemId(position:Int)=position.toLong()
  override fun getView(position:Int,convertView:View?,parent:ViewGroup):View=((convertView as? MailboxRow)?:MailboxRow()).also{it.m=mailboxSnapshot[position];it.contentDescription=mailboxSnapshot[position].optString("name");it.invalidate()}
 }
 // Last so every view, paint and adapter above is initialised first.
 init{
  orientation=VERTICAL;setBackgroundColor(EpocTheme().paper);Ui.watch(this,"email-locale"){render()}
  val toolbar=NativeToolbar.row(context,emptyList());this.toolbar=toolbar
  val groups=listOf(listOf("email.new","email.reply","email.replyAll","email.forward"),listOf("email.archive","email.trash","email.flag","email.read"),listOf("email.move"),listOf("email.refresh"))
  val labels=mapOf("email.new" to "Nieuw","email.replyAll" to "Allen","email.flag" to "★","email.move" to "Map ▾")
  groups.forEachIndexed{at,ids->if(at>0)toolbar.addView(View(context).apply{UiStyle.watch(this,"email-toolbar-rule"){setBackgroundColor(UiStyle.current().border)}},LayoutParams(dp(1),-1).apply{setMargins(dp(4),dp(8),dp(4),dp(8))})
   ids.forEach{id->val c=command(id);toolbar.addView(NativeToolbar.selector(context,c){when(id){"email.read"->Ui.text(if(c.checkedNow!!.invoke())"Ongelezen" else "Gelezen");else->Ui.text(labels[id]?:Ui.commandKey(c.label))}},LayoutParams(-2,-1))}}
  addView(toolbar,LayoutParams(-1,dp(36)));addView(status,LayoutParams(-1,-2))
  sidebar.addView(NativeToolbar.selector(context,command("email.accounts")){accountLabel()+" ▾"}.apply{gravity=Gravity.CENTER_VERTICAL or Gravity.START},LayoutParams(-1,dp(32)))
  sidebar.addView(mailboxes,LayoutParams(-1,0,1f))
  readerBand.addView(readerSubject,LayoutParams(-1,-2));readerBand.addView(readerMeta,LayoutParams(-1,-2).apply{topMargin=dp(4)})
  reader.addView(LinearLayout(context).apply{orientation=VERTICAL;addView(readerBand,LayoutParams(-1,-2));addView(readerRule,LayoutParams(-1,dp(1)));addView(detail,LayoutParams(-1,-2))})
  listPane.addView(header,LayoutParams(-1,dp(24)));listPane.addView(list,LayoutParams(-1,0,1f))
  val content=FrameLayout(context);content.addView(listPane,FrameLayout.LayoutParams(-1,-1));content.addView(reader,FrameLayout.LayoutParams(-1,-1))
  val body=LinearLayout(context);body.addView(sidebar,LayoutParams(dp(180),-1));body.addView(sidebarRule,LayoutParams(dp(1),-1));body.addView(content,LayoutParams(0,-1,1f));addView(body,LayoutParams(-1,0,1f))
  UiStyle.watch(this,"email-theme"){val t=UiStyle.current();setBackgroundColor(t.paper);list.setBackgroundColor(t.paper);list.cacheColorHint=t.paper;mailboxes.setBackgroundColor(t.paper);mailboxes.cacheColorHint=t.paper;detail.setTextColor(t.ink);readerSubject.setTextColor(t.ink);readerMeta.setTextColor(t.muted);readerBand.setBackgroundColor(t.surface);readerRule.setBackgroundColor(t.border);sidebarRule.setBackgroundColor(t.border);status.setTextColor(t.ink);header.invalidate();list.invalidateViews();mailboxes.invalidateViews()}
  list.adapter=messageAdapter;mailboxes.adapter=mailboxAdapter
  list.onItemClickListener=AdapterView.OnItemClickListener{_,_,position,_->shown.getOrNull(position)?.let{open(it)}}
  list.onItemSelectedListener=object:AdapterView.OnItemSelectedListener{override fun onItemSelected(p:AdapterView<*>?,v:View?,position:Int,id:Long){shown.getOrNull(position)?.let{focusId=it.optString("id");renderRows()}};override fun onNothingSelected(p:AdapterView<*>?){}}
  mailboxes.onItemClickListener=AdapterView.OnItemClickListener{_,_,position,_->mailboxSnapshot.getOrNull(position)?.let{selectFolder(it.optString("id"))}}
  applyMode()
 }
}
