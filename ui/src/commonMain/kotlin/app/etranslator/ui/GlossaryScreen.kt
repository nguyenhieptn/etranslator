@file:OptIn(ExperimentalMaterial3Api::class)

package app.etranslator.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.etranslator.data.Glossary
import app.etranslator.data.GlossaryStore
import app.etranslator.data.domainLabel
import app.etranslator.data.langName
import app.etranslator.text.S

/**
 * Sửa mô tả lĩnh vực và bảng thuật ngữ. Lưu ngay khi đổi (không cần bấm Lưu).
 * Thuật ngữ theo từng chiều dịch; "Cá nhân" áp dụng cho mọi lĩnh vực và được ưu tiên khi trùng.
 */
@Composable
fun GlossaryScreen(
    store: GlossaryStore,
    selected: String,
    myLang: String,
    theirLang: String,
    onSelect: (String) -> Unit,
    onClose: () -> Unit,
    /** Mô tả lĩnh vực chỉ engine Audio Realtime dùng; máy không có engine đó (iPhone) thì ẩn. */
    showDescription: Boolean = true,
) {
    var g by remember { mutableStateOf(store.load()) }
    GlossaryContent(
        g = g,
        selected = selected,
        myLang = myLang,
        theirLang = theirLang,
        onUpdate = {
            g = it
            store.save(it)
        },
        onSelect = onSelect,
        onClose = onClose,
        showDescription = showDescription,
    )
}

/** Phần vẽ của màn Thuật ngữ; [onUpdate] nhận bảng thuật ngữ mới sau mỗi lần sửa. */
@Composable
fun GlossaryContent(
    g: Glossary,
    selected: String,
    myLang: String,
    theirLang: String,
    onUpdate: (Glossary) -> Unit,
    onSelect: (String) -> Unit,
    onClose: () -> Unit,
    /** Mô tả lĩnh vực chỉ engine Audio Realtime dùng; máy không có engine đó (iPhone) thì ẩn. */
    showDescription: Boolean = true,
) {
    val lang = LocalUiLang.current
    var domainId by rememberSaveable { mutableStateOf(selected) }
    var personal by rememberSaveable { mutableStateOf(false) }
    val dirs = listOf(theirLang to myLang, myLang to theirLang).distinct().filter { it.first != it.second }
    var dirIndex by rememberSaveable { mutableStateOf(0) }
    val (src, tgt) = dirs.getOrElse(dirIndex) { dirs.firstOrNull() ?: (theirLang to myLang) }
    val key = Glossary.dir(src, tgt)
    val domain = g.domain(domainId)
    val terms = (if (personal) g.personal[key] else domain.terms[key]).orEmpty()

    fun setTerms(map: Map<String, String>) = onUpdate(
        if (personal) g.copy(personal = g.personal + (key to map))
        else g.withDomain(domain.copy(terms = domain.terms + (key to map)))
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(str(S.glossary_title)) },
                navigationIcon = {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = str(S.action_back)) }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Hint(str(if (showDescription) S.glossary_intro else S.ios_glossary_intro), Modifier.padding(horizontal = 4.dp))

            SectionCard(str(S.domain)) {
                Chips(null, g.domains.map { it.id to domainLabel(lang, it) }, domainId) {
                    domainId = it
                    personal = false
                    onSelect(it) // lĩnh vực đang xem trở thành lĩnh vực đang dùng (lưu khi bấm Lưu ở Cài đặt)
                }
                if (showDescription) Field(str(S.domain_desc_label), domain.description, str(S.domain_desc_hint), singleLine = false) {
                    onUpdate(g.withDomain(domain.copy(description = it)))
                }
            }

            SectionCard(str(S.terms_section)) {
                Chips(str(S.table), listOf(false to domainLabel(lang, domain), true to str(S.personal_table)), personal) { personal = it }
                if (dirs.size > 1) {
                    Chips(str(S.direction), dirs.mapIndexed { i, (a, b) -> i to "${langName(lang, a)} → ${langName(lang, b)}" }, dirIndex) {
                        dirIndex = it
                    }
                }
                Hint(str(S.terms_count, terms.size, langName(LocalUiLang.current, src), langName(LocalUiLang.current, tgt)))

                AddTerm(src, tgt) { a, b -> setTerms(terms + (a to b)) }

                if (terms.isNotEmpty()) {
                    Column {
                        terms.forEach { (a, b) ->
                            HorizontalDivider()
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(a, Modifier.weight(1f).padding(end = 8.dp), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                                Text(b, Modifier.weight(1f).padding(end = 4.dp), style = MaterialTheme.typography.bodyLarge)
                                IconButton(onClick = { setTerms(terms - a) }) {
                                    Icon(Icons.Default.Delete, contentDescription = str(S.delete_term, a))
                                }
                            }
                        }
                    }
                }

                BulkPaste { lines -> setTerms(terms + Glossary.parseLines(lines)) }

                if (!personal) {
                    OutlinedButton(
                        onClick = { onUpdate(g.withDomain(Glossary.defaults.domain(domain.id))) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text(str(S.reset_domain, domainLabel(lang, domain))) }
                }
            }
        }
    }
}

@Composable
private fun AddTerm(src: String, tgt: String, onAdd: (String, String) -> Unit) {
    var a by rememberSaveable { mutableStateOf("") }
    var b by rememberSaveable { mutableStateOf("") }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(a, { a = it }, Modifier.weight(1f), label = { Text(langName(LocalUiLang.current, src)) }, singleLine = true)
        OutlinedTextField(b, { b = it }, Modifier.weight(1f), label = { Text(langName(LocalUiLang.current, tgt)) }, singleLine = true)
    }
    Button(
        onClick = { onAdd(a.trim(), b.trim()); a = ""; b = "" },
        enabled = a.isNotBlank() && b.isNotBlank(),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) { Text(str(S.add_term)) }
}

@Composable
private fun BulkPaste(onAdd: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    Disclosure(str(S.bulk_paste), open) { open = !open }
    if (!open) return
    OutlinedTextField(
        text, { text = it }, Modifier.fillMaxWidth(),
        label = { Text(str(S.bulk_label)) },
        placeholder = { Text("报价 = báo giá\n交期 = thời gian giao hàng") },
        minLines = 4,
    )
    Button(onClick = { onAdd(text); text = ""; open = false }, enabled = text.isNotBlank()) { Text(str(S.bulk_add)) }
}
