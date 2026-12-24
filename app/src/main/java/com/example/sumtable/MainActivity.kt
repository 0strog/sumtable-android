package com.example.sumtable

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.launch

data class Person(val name: String, val sum: Long)

// Служебные строки-заглушки ("Фамилия", "Фамилия 1", ...) не считаются
// ни в количестве фамилий, ни в общей сумме и показываются пустыми.
private fun isPlaceholderName(name: String): Boolean =
    Regex("^Фамилия( \\d+)?$").matches(name.trim())

// Разбор суммы из голосовой фразы: цифры или русские числительные прописью
// (пример: "тысяча пятьсот" -> 1500).
private val NUM_UNITS = mapOf(
    "ноль" to 0L, "один" to 1L, "одна" to 1L, "одно" to 1L,
    "два" to 2L, "две" to 2L, "три" to 3L, "четыре" to 4L,
    "пять" to 5L, "шесть" to 6L, "семь" to 7L, "восемь" to 8L, "девять" to 9L
)
private val NUM_TEENS = mapOf(
    "десять" to 10L, "одиннадцать" to 11L, "двенадцать" to 12L,
    "тринадцать" to 13L, "четырнадцать" to 14L, "пятнадцать" to 15L,
    "шестнадцать" to 16L, "семнадцать" to 17L, "восемнадцать" to 18L,
    "девятнадцать" to 19L
)
private val NUM_TENS = mapOf(
    "двадцать" to 20L, "тридцать" to 30L, "сорок" to 40L,
    "пятьдесят" to 50L, "шестьдесят" to 60L, "семьдесят" to 70L,
    "восемьдесят" to 80L, "девяносто" to 90L
)
private val NUM_HUNDREDS = mapOf(
    "сто" to 100L, "двести" to 200L, "триста" to 300L, "четыреста" to 400L,
    "пятьсот" to 500L, "шестьсот" to 600L, "семьсот" to 700L,
    "восемьсот" to 800L, "девятьсот" to 900L
)
private val NUM_SCALES = mapOf(
    "тысяча" to 1_000L, "тысячи" to 1_000L, "тысяч" to 1_000L,
    "миллион" to 1_000_000L, "миллиона" to 1_000_000L, "миллионов" to 1_000_000L
)
private val NUMBER_WORDS: Set<String> =
    NUM_UNITS.keys + NUM_TEENS.keys + NUM_TENS.keys + NUM_HUNDREDS.keys + NUM_SCALES.keys

private fun parseAmount(tokens: List<String>): Long? {
    val digitTokens = tokens.filter { t -> t.any { it.isDigit() } }
    if (digitTokens.isNotEmpty()) {
        return digitTokens.joinToString("").filter { it.isDigit() }.toLongOrNull()
    }
    var total = 0L
    var current = 0L
    var found = false
    for (token in tokens) {
        val scale = NUM_SCALES[token]
        if (scale != null) {
            total += if (current == 0L) scale else current * scale
            current = 0L
            found = true
            continue
        }
        val add = NUM_UNITS[token] ?: NUM_TEENS[token] ?: NUM_TENS[token] ?: NUM_HUNDREDS[token]
        if (add != null) {
            current += add
            found = true
        }
    }
    return if (found) total + current else null
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SumTableApp()
        }
    }
}

@Composable
fun SumTableApp() {
    val context = LocalContext.current
    val prefs = remember {
        context.getSharedPreferences("sums", Context.MODE_PRIVATE)
    }

    // Тема: по умолчанию как в системе, переключатель запоминает выбор
    val systemDark = isSystemInDarkTheme()
    var darkTheme by remember {
        mutableStateOf(
            if (prefs.contains("dark_theme")) {
                prefs.getBoolean("dark_theme", false)
            } else {
                systemDark
            }
        )
    }
    fun setDarkTheme(value: Boolean) {
        darkTheme = value
        prefs.edit().putBoolean("dark_theme", value).apply()
    }

    // Список фамилий: хранится в настройках, при первом запуске - из Names.kt
    var people by remember {
        val stored = if (prefs.contains("names_list")) {
            prefs.getString("names_list", "")
                ?.split("\n")
                ?.filter { it.isNotEmpty() }
                ?: emptyList()
        } else {
            SURNAMES
        }
        mutableStateOf(
            stored.map { name -> Person(name, prefs.getLong(name, 0L)) }
        )
    }
    var voiceMessage by remember { mutableStateOf("") }
    var editingIndex by remember { mutableStateOf(-1) }
    var draft by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var showResetDialog by remember { mutableStateOf(false) }
    var globalPurpose by remember {
        mutableStateOf(prefs.getString("global_purpose", "") ?: "")
    }
    fun setGlobalPurpose(value: String) {
        globalPurpose = value
        prefs.edit().putString("global_purpose", value).apply()
    }
    var editingPurpose by remember { mutableStateOf(false) }
    var hadPurposeFocus by remember { mutableStateOf(false) }
    val purposeFocusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    fun saveSums(list: List<Person>) {
        val editor = prefs.edit()
        list.forEach { editor.putLong(it.name, it.sum) }
        editor.apply()
    }

    fun saveNames(list: List<Person>) {
        val editor = prefs.edit()
        editor.putString("names_list", list.joinToString("\n") { it.name })
        list.forEach { editor.putLong(it.name, it.sum) }
        editor.apply()
    }

    fun addAt(index: Int, delta: Long) {
        people = people.mapIndexed { i, p ->
            if (i == index) p.copy(sum = p.sum + delta) else p
        }
        saveSums(people)
    }

    fun setSum(index: Int, value: Long) {
        people = people.mapIndexed { i, p ->
            if (i == index) p.copy(sum = value) else p
        }
        saveSums(people)
    }

    fun startEdit(index: Int) {
        editingIndex = index
        draft = ""
    }

    fun commitEdit() {
        val index = editingIndex
        if (index !in people.indices) {
            editingIndex = -1
            return
        }
        val newName = draft.trim()
        val old = people[index]
        if (newName.isEmpty() || newName == old.name) {
            editingIndex = -1
            return
        }
        if (people.withIndex().any { (i, p) -> i != index && p.name == newName }) {
            voiceMessage = "Такая фамилия уже есть"
            return
        }
        people = people.mapIndexed { i, p ->
            if (i == index) p.copy(name = newName) else p
        }
        // Переносим сумму на новый ключ, чтобы она не потерялась при переименовании
        val editor = prefs.edit()
        editor.putLong(newName, old.sum)
        editor.remove(old.name)
        editor.apply()
        saveNames(people)
        editingIndex = -1
        voiceMessage = ""
    }

    fun scrollToPerson(peopleIndex: Int) {
        scope.launch {
            val visible = people.withIndex().filter { iv ->
                searchQuery.isBlank() ||
                    iv.value.name.contains(searchQuery.trim(), ignoreCase = true)
            }
            val pos = visible.indexOfFirst { it.index == peopleIndex }
            if (pos < 0) return@launch
            val info = listState.layoutInfo
            val item = info.visibleItemsInfo.firstOrNull { it.index == pos }
            val offset = if (item != null) {
                -(info.viewportSize.height / 2 - item.size / 2)
            } else {
                0
            }
            listState.animateScrollToItem(pos, offset)
        }
    }

    fun addPerson() {
        var candidate = "Фамилия"
        var n = 1
        while (people.any { it.name == candidate }) {
            n++
            candidate = "Фамилия $n"
        }
        people = people + Person(candidate, 0L)
        saveNames(people)
        editingIndex = people.lastIndex
        draft = ""
        scrollToPerson(people.lastIndex)
    }

    fun deleteAt(index: Int) {
        val removed = people[index]
        people = people.filterIndexed { i, _ -> i != index }
        prefs.edit().remove(removed.name).apply()
        saveNames(people)
        if (editingIndex == index) editingIndex = -1
        if (editingIndex > index) editingIndex--
    }

    fun sortPeople() {
        val collator = java.text.Collator.getInstance(Locale("ru"))
        // Пустые строки (заглушки) при сортировке всегда уходят в конец,
        // среди настоящих фамилий они не перемешиваются.
        people = people.sortedWith { a, b ->
            val aEmpty = isPlaceholderName(a.name)
            val bEmpty = isPlaceholderName(b.name)
            when {
                aEmpty && bEmpty -> 0
                aEmpty -> 1
                bEmpty -> -1
                else -> collator.compare(a.name, b.name)
            }
        }
        saveNames(people)
        editingIndex = -1
    }

    fun movePerson(index: Int, delta: Int) {
        val target = index + delta
        if (target !in people.indices) return
        val newList = people.toMutableList()
        java.util.Collections.swap(newList, index, target)
        people = newList
        saveNames(people)
        if (editingIndex == index) editingIndex = target
        else if (editingIndex == target) editingIndex = index
        scrollToPerson(target)
    }

    fun resetAllSums() {
        people = people.map { it.copy(sum = 0L) }
        saveSums(people)
        editingIndex = -1
        voiceMessage = ""
        showResetDialog = false
    }

    // --- Голосовой ввод: фраза вида "Иванов 500" ---
    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val phrase = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                .orEmpty()
            val tokens = phrase.lowercase().replace('ё', 'е')
                .split(Regex("[^a-zа-я0-9]+"))
                .filter { it.isNotEmpty() }
            val amount = parseAmount(tokens)
            val query = tokens
                .filter { t -> t.none { it.isDigit() } && t !in NUMBER_WORDS }
                .joinToString(" ")
                .trim()
            val index = people.withIndex().firstOrNull { (_, p) ->
                val n = p.name.lowercase()
                !isPlaceholderName(p.name) && query.isNotEmpty() &&
                    (n.startsWith(query) || n.contains(query))
            }?.index ?: -1
            if (amount != null && index >= 0) {
                addAt(index, amount)
                voiceMessage = "Прибавлено ${people[index].name}: $amount"
            } else {
                voiceMessage = "Не понял фразу: «$phrase»"
            }
        }
    }

    val launchVoice = {
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Фамилия и сумма")
            }
            voiceLauncher.launch(intent)
        } catch (e: Exception) {
            voiceMessage = "Голосовой ввод недоступен на этом устройстве"
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchVoice()
        } else {
            voiceMessage = "Нет разрешения на микрофон"
        }
    }

    fun onMicClick() {
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            launchVoice()
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val realPeople = people.filter { !isPlaceholderName(it.name) }
    val total = realPeople.sumOf { it.sum }
    val realCount = realPeople.size
    val zeroCount = realPeople.count { it.sum == 0L }
    val totalText = NumberFormat.getIntegerInstance(Locale("ru"))
        .format(total) + " ₽"

    val visiblePeople = people.withIndex().filter { iv ->
        searchQuery.isBlank() ||
            iv.value.name.contains(searchQuery.trim(), ignoreCase = true)
    }

    LaunchedEffect(editingPurpose) {
        if (editingPurpose) purposeFocusRequester.requestFocus()
    }

    MaterialTheme(
        colorScheme = if (darkTheme) darkColorScheme() else lightColorScheme()
    ) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Общая сумма", style = MaterialTheme.typography.titleMedium)
                        Text(totalText, style = MaterialTheme.typography.displaySmall)
                        Row {
                            Text("Фамилий: $realCount", style = MaterialTheme.typography.titleMedium)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text("Не сдало: ", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "$zeroCount",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    if (editingPurpose) {
                        OutlinedTextField(
                            value = globalPurpose,
                            onValueChange = { setGlobalPurpose(it) },
                            modifier = Modifier
                                .width(150.dp)
                                .focusRequester(purposeFocusRequester)
                                .onFocusChanged { state ->
                                    if (state.isFocused) {
                                        hadPurposeFocus = true
                                    } else if (hadPurposeFocus) {
                                        hadPurposeFocus = false
                                        editingPurpose = false
                                    }
                                },
                            singleLine = true,
                            placeholder = { Text("На что сбор") },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Text,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = { editingPurpose = false }
                            )
                        )
                    } else {
                        Text(
                            globalPurpose.ifEmpty { "На что сбор ✏️" },
                            color = if (globalPurpose.isEmpty()) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier
                                .width(150.dp)
                                .clickable {
                                    hadPurposeFocus = false
                                    editingPurpose = true
                                }
                                .padding(8.dp),
                            maxLines = 2
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Тёмная тема")
                        Spacer(modifier = Modifier.width(4.dp))
                        Switch(
                            checked = darkTheme,
                            onCheckedChange = { setDarkTheme(it) }
                        )
                    }
                    Button(onClick = { sortPeople() }) {
                        Text("Сортировка А→Я")
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(onClick = { showResetDialog = true }) {
                        Text("Сброс")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = { addPerson() }) {
                            Text("+ Фамилия")
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(onClick = { onMicClick() }) {
                            Text("🎤")
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier
                            .width(150.dp)
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outline,
                                RoundedCornerShape(4.dp)
                            )
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        decorationBox = { inner ->
                            Box {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        "Поиск",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                                inner()
                            }
                        }
                    )
                }
                if (voiceMessage.isNotEmpty()) {
                    Text(voiceMessage, color = MaterialTheme.colorScheme.error)
                }

                LazyColumn(state = listState) {
                    itemsIndexed(visiblePeople, key = { _, iv -> iv.value.name }) { _, (index, person) ->
                        if (editingIndex == index) {
                            Column(
                                modifier = Modifier.padding(vertical = 6.dp)
                            ) {
                                OutlinedTextField(
                                    value = draft,
                                    onValueChange = { draft = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true,
                                    label = { Text("Новая фамилия") },
                                    placeholder = { Text(person.name) }
                                )
                                Row {
                                    Button(onClick = { commitEdit() }) {
                                        Text("Сохранить")
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    TextButton(onClick = { editingIndex = -1 }) {
                                        Text("Отмена")
                                    }
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier.padding(vertical = 6.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        if (isPlaceholderName(person.name)) "✏️" else person.name + " ✏️",
                                        modifier = Modifier
                                            .clickable { startEdit(index) }
                                            .padding(vertical = 8.dp),
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                    )
                                        Spacer(modifier = Modifier.weight(1f))
                                        TextButton(onClick = { deleteAt(index) }, modifier = Modifier.width(32.dp), contentPadding = PaddingValues(0.dp)) {
                                            Text("✕")
                                        }
                                        TextButton(
                                            onClick = { movePerson(index, -1) },
                                            modifier = Modifier.width(32.dp),
                                            enabled = index > 0,
                                            contentPadding = PaddingValues(0.dp)
                                        ) {
                                            Text("↑")
                                        }
                                        TextButton(
                                            onClick = { movePerson(index, 1) },
                                            modifier = Modifier.width(32.dp),
                                            enabled = index < people.lastIndex,
                                            contentPadding = PaddingValues(0.dp)
                                        ) {
                                            Text("↓")
                                        }
                                        TextButton(onClick = { setSum(index, 0L) }, modifier = Modifier.width(32.dp), contentPadding = PaddingValues(0.dp)) {
                                            Text("0")
                                        }
                                    BasicTextField(
                                        value = person.sum.toString(),
                                        onValueChange = { text ->
                                            val digits = text.filter { it.isDigit() }
                                            setSum(index, digits.toLongOrNull() ?: 0L)
                                        },
                                        modifier = Modifier
                                            .width(86.dp)
                                            .border(
                                                if (person.sum != 0L) 1.5.dp else 1.dp,
                                                if (person.sum != 0L) Color(0xFF43A047) else MaterialTheme.colorScheme.outline,
                                                RoundedCornerShape(4.dp)
                                            )
                                            .background(
                                                if (person.sum != 0L) {
                                                    if (darkTheme) Color(0xFF14532D) else Color(0xFFE8F5E9)
                                                } else {
                                                    Color.Transparent
                                                },
                                                RoundedCornerShape(4.dp)
                                            )
                                            .padding(horizontal = 8.dp, vertical = 10.dp),
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.Number
                                        ),
                                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                                            color = if (person.sum != 0L) {
                                                if (darkTheme) Color(0xFF81C784) else Color(0xFF2E7D32)
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            }
                                        )
                                    )
                                }
                                Row {
                                    AmountButton("+100") { addAt(index, 100L) }
                                    Spacer(modifier = Modifier.width(4.dp))
                                    AmountButton("+500") { addAt(index, 500L) }
                                    Spacer(modifier = Modifier.width(4.dp))
                                    AmountButton("+1000") { addAt(index, 1000L) }
                                }
                            }
                        }
                    }
                    item {
                        val zeroNames = visiblePeople
                            .map { it.value }
                            .filter { !isPlaceholderName(it.name) && it.sum == 0L }
                            .map { it.name }
                        if (zeroNames.isNotEmpty()) {
                            Text(
                                "Без суммы: " + zeroNames.joinToString(", "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)
                            )
                        }
                    }
                }
            }
            if (showResetDialog) {
                AlertDialog(
                    onDismissRequest = { showResetDialog = false },
                    title = { Text("Сброс?") },
                    text = { Text("Все суммы станут по нулям. Сами фамилии останутся.") },
                    confirmButton = {
                        Button(onClick = { resetAllSums() }) {
                            Text("Сбросить")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showResetDialog = false }) {
                            Text("Отмена")
                        }
                    }
                )
            }
        }
    }
}

@Composable
fun AmountButton(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.primary)
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = MaterialTheme.colorScheme.onPrimary,
            style = MaterialTheme.typography.labelMedium
        )
    }
}
