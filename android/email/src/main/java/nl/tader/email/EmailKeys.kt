package nl.tader.email
import android.view.KeyEvent
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Gmail-style single-key map. Pure so it can be unit-tested; sequences (`g i`, `*a`) time out after 1s. */
internal class EmailKeyMap(private val clock:()->Long={android.os.SystemClock.uptimeMillis()}){
 companion object{
  const val PENDING="pending"
  val shortcuts=listOf("c" to "Nieuw bericht","r" to "Beantwoorden","a" to "Allen beantwoorden","f" to "Doorsturen","e" to "Archiveren","#" to "Verwijderen","s" to "Markeren ★","v" to "Verplaatsen naar map","Shift+I" to "Markeer als gelezen","Shift+U" to "Markeer als ongelezen","j / k" to "Volgende / vorige","o / Enter" to "Openen","u / Esc" to "Terug naar lijst","x" to "Selecteren","Shift+↑/↓" to "Selectie uitbreiden","* a / * n" to "Alles / niets selecteren","/" to "Zoeken","g i / g a / g s" to "Ga naar Inbox / Archief / Verzonden","?" to "Sneltoetsen")
 }
 private var prefix=0.toChar();private var at=0L
 /** Returns a command id, [PENDING] when the key starts a sequence, or null when the key is not ours. */
 fun resolve(ch:Char,code:Int,reading:Boolean):String?{
  val now=clock();val p=if(now-at<=1000)prefix else 0.toChar();prefix=0.toChar()
  if(p=='g')return when(ch){'i'->"email.go.inbox";'a'->"email.go.archive";'s'->"email.go.sent";else->null}
  if(p=='*')return when(ch){'a'->"email.select.all";'n'->"email.select.none";else->null}
  return when{
   ch=='g'->{prefix='g';at=now;PENDING}
   ch=='*'->{prefix='*';at=now;PENDING}
   ch=='c'->"email.new"; ch=='r'->"email.reply"; ch=='a'->"email.replyAll"; ch=='f'->"email.forward"
   ch=='e'->"email.archive"; ch=='#'->"email.trash"; ch=='s'->"email.flag"; ch=='v'->"email.move"
   ch=='I'->"email.markRead"; ch=='U'->"email.markUnread"
   ch=='j'->"email.next"; ch=='k'->"email.previous"; ch=='x'->"email.toggle"
   ch=='o'||code==KeyEvent.KEYCODE_ENTER||code==KeyEvent.KEYCODE_DPAD_CENTER->if(reading)null else "email.open"
   ch=='u'->"email.back"; code==KeyEvent.KEYCODE_ESCAPE->if(reading)"email.back" else null
   ch=='/'->"email.search"; ch=='?'->"email.help"
   else->null
  }
 }
}

internal object EmailFormat{
 /** The name shown for an account: the server's displayName (set in the web UI), else the Switchboard name, else the id.
  *  Presentation only; everything stored (selection, folders, drafts, outbox, cache) stays keyed by the connection id. */
 fun accountName(row:org.json.JSONObject?):String=row?.let{r->listOf("displayName","name","label","id").firstNotNullOfOrNull{r.optString(it).trim().takeIf{v->v.isNotEmpty()}}}.orEmpty()
 /** "14:02" for today, "4 nov." this year, otherwise with the year. */
 fun shortDate(raw:String,now:ZonedDateTime,locale:Locale):String=try{
  val at=Instant.parse(raw).atZone(now.zone)
  when{at.toLocalDate()==now.toLocalDate()->at.format(DateTimeFormatter.ofPattern("HH:mm",locale));at.year==now.year->at.format(DateTimeFormatter.ofPattern("d MMM",locale));else->at.format(DateTimeFormatter.ofPattern("d MMM yyyy",locale))}
 }catch(_:Exception){""}
 /** Selection wins; otherwise the focused row; never both. */
 fun targets(checked:Collection<String>,focused:String?):List<String> = if(checked.isNotEmpty())checked.toList()else listOfNotNull(focused?.takeIf{it.isNotEmpty()})
 fun unread(mailbox:org.json.JSONObject):Int=listOf("unreadCount","unreadEmails","unread").firstNotNullOfOrNull{k->mailbox.optInt(k,-1).takeIf{it>=0}}?:0
 /** Switchboard email-v1 `email.messages.move` input {id,destinationId,sourceCollectionId?} (additionalProperties:false, minLength 1).
  *  The source is the open mailbox, else the message's only collection; it is omitted when unknown, never sent empty. */
 fun moveArgs(id:String,destination:String,openCollection:String,message:org.json.JSONObject?):org.json.JSONObject{
  val source=openCollection.ifEmpty{message?.optJSONArray("collectionIds")?.takeIf{it.length()==1}?.optString(0).orEmpty()}
  return org.json.JSONObject().put("id",id).put("destinationId",destination).apply{if(source.isNotEmpty())put("sourceCollectionId",source)}
 }
 /** Archive is a move to the archive-role mailbox. The source is the inbox-role mailbox when the message is in it
  *  (Gmail archive removes only INBOX, so a label view must not name its label as the source); otherwise as moveArgs.
  *  Returns null when the message already lists the archive mailbox in its collectionIds: nothing to write. */
 fun archiveArgs(id:String,archive:String,inbox:String,openCollection:String,message:org.json.JSONObject?):org.json.JSONObject?{
  val ids=message?.optJSONArray("collectionIds")?.let{a->(0 until a.length()).map{a.optString(it)}}.orEmpty()
  if(archive in ids)return null
  return moveArgs(id,archive,if(inbox.isNotEmpty()&&inbox in ids)inbox else openCollection,message)
 }
 /** "Map ▾" destinations: trash has its own operation; drafts/sent/virtual or read-only mailboxes are refused by adapters (Gmail: INBOX/SPAM/Label_* only). */
 fun moveTarget(mailbox:org.json.JSONObject,from:String):Boolean=mailbox.optString("id").let{it.isNotEmpty()&&it!=from}&&mailbox.optString("role") !in setOf("trash","drafts","sent")&&mailbox.optString("kind")!="virtual"&&mailbox.opt("canWrite")!=false
}
