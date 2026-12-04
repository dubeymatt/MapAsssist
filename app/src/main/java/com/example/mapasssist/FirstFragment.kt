package com.example.mapasssist

import android.os.Bundle
import androidx.fragment.app.Fragment
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.GridLayoutManager
import androidx.appcompat.widget.PopupMenu
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import android.widget.EditText
import android.widget.ArrayAdapter
import android.content.res.ColorStateList
import androidx.core.content.ContextCompat
import androidx.appcompat.widget.SearchView
import com.example.mapasssist.data.TextFile
import com.example.mapasssist.data.TextFileViewModel
import com.example.mapasssist.databinding.FragmentFirstBinding
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class FirstFragment : Fragment() {

    private var _binding: FragmentFirstBinding? = null
    private val binding get() = _binding!!

    private val viewModel: TextFileViewModel by viewModels()
    private var sortAlphabetically = false
    private var sortNumerically = false
    private var currentFiles = emptyList<TextFile>()
    private var cardAdapter: TextFileListAdapter? = null
    private var searchQuery = ""
    private val stagedUpdates = mutableMapOf<Int, TextFile>()
    private val stagedDeletes = mutableMapOf<Int, TextFile>()
    private var nextDraftId = -1

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentFirstBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val preferences = requireContext().getSharedPreferences("map_assist", 0)
        when (preferences.getInt("sort_mode", 3)) { 2 -> sortAlphabetically = true; 3 -> sortNumerically = true }
        lateinit var adapter: TextFileListAdapter
        adapter = TextFileListAdapter({ textFile ->
            val bundle = Bundle().apply {
                putInt("textFileId", textFile.id)
                putString("textFileMapNo", textFile.mapNo)
                putString("textFileTitle", textFile.title)
            }
            findNavController().navigate(R.id.action_FirstFragment_to_SecondFragment, bundle)
        }, { stageUpdate(adapter, it) }, { stageDelete(adapter, it) }, { file -> shareMapAndDnc(file) })
        cardAdapter = adapter
        binding.recyclerview.adapter = adapter
        binding.dncsRefresh.setOnRefreshListener {
            viewLifecycleOwner.lifecycleScope.launch {
                runCatching { FirebaseSharedLibrary.refresh(requireContext()) }
                binding.dncsRefresh.isRefreshing = false
            }
        }
        val addButton = requireActivity().findViewById<com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton>(R.id.add_fab)
        var fabTransitioning = false
        binding.recyclerview.addOnScrollListener(object : androidx.recyclerview.widget.RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: androidx.recyclerview.widget.RecyclerView, dx: Int, dy: Int) {
                if (adapter.editMode || fabTransitioning || dy == 0) return
                if (dy > 0 && addButton.isExtended) {
                    fabTransitioning = true
                    addButton.shrink(object : com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton.OnChangedCallback() {
                        override fun onShrunken(extendedFab: com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton) { fabTransitioning = false }
                    })
                } else if (dy < 0 && !addButton.isExtended) {
                    fabTransitioning = true
                    addButton.extend(object : com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton.OnChangedCallback() {
                        override fun onExtended(extendedFab: com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton) { fabTransitioning = false }
                    })
                }
            }
        })
        configureToolbarMenu(adapter)
        val savedGrid = preferences.getBoolean("grid_view", false)
        binding.viewToggle.check(if (savedGrid) R.id.grid_view_button else R.id.list_view_button)
        binding.recyclerview.layoutManager = if (savedGrid) GridLayoutManager(requireContext(), 2) else LinearLayoutManager(requireContext())
        adapter.setGridMode(savedGrid)
        applyViewToggleAccent(if (savedGrid) R.id.grid_view_button else R.id.list_view_button)
        val appAccent = AccentPreferences.control(requireContext())
        binding.editCardsButton.iconTint = ColorStateList.valueOf(appAccent)
        binding.filterButton.iconTint = ColorStateList.valueOf(appAccent)

        binding.viewToggle.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val grid = checkedId == R.id.grid_view_button
            preferences.edit().putBoolean("grid_view", grid).apply()
            binding.recyclerview.layoutManager = if (grid) GridLayoutManager(requireContext(), 2) else LinearLayoutManager(requireContext())
            adapter.setGridMode(grid)
            applyViewToggleAccent(checkedId)
        }

        binding.editCardsButton.setOnClickListener {
            if (adapter.editMode) confirmStagedChanges(adapter)
            else MaterialAlertDialogBuilder(requireContext()).setTitle("Enable edit mode?").setMessage("Renaming or deleting DNC cards makes permanent changes to your saved data.").setNegativeButton("Cancel", null).setPositiveButton("Continue") { _, _ ->
                adapter.editMode = true
                binding.editCardsButton.setIconResource(R.drawable.ic_check)
                binding.editCardsButton.backgroundTintList = ColorStateList.valueOf(AccentPreferences.control(requireContext()))
                binding.editCardsButton.iconTint = ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.on_primary))
                addButton.extend()
                configureAddButton(adapter, true)
            }.show()
        }

        configureAddButton(adapter, false)

        binding.filterButton.setOnClickListener { anchor ->
            PopupMenu(requireContext(), anchor).apply {
                menu.add(0, 1, 0, "Date edited").isChecked = !sortAlphabetically && !sortNumerically
                menu.add(0, 2, 1, "Alphabetically").isChecked = sortAlphabetically
                menu.add(0, 3, 2, "Numerically").isChecked = sortNumerically
                menu.setGroupCheckable(0, true, true)
                setOnMenuItemClickListener { item ->
                    sortAlphabetically = item.itemId == 2
                    sortNumerically = item.itemId == 3
                    preferences.edit().putInt("sort_mode", item.itemId).apply()
                    submitSorted(adapter)
                    binding.recyclerview.post { binding.recyclerview.scrollToPosition(0) }
                    true
                }
                show()
            }
        }

        viewModel.allTextFiles.observe(viewLifecycleOwner) { files ->
            if (!adapter.editMode) currentFiles = files
            submitSorted(adapter)
            binding.emptyView.visibility = if (currentFiles.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    private fun applyViewToggleAccent(selectedId: Int) {
        val accent = AccentPreferences.control(requireContext())
        val surface = ContextCompat.getColor(requireContext(), R.color.surface_container)
        listOf(R.id.list_view_button, R.id.grid_view_button).forEach { id ->
            binding.viewToggle.findViewById<com.google.android.material.button.MaterialButton>(id).apply {
                val selected = id == selectedId
                backgroundTintList = ColorStateList.valueOf(if (selected) AccentPreferences.primaryContainer(requireContext()) else surface)
                iconTint = ColorStateList.valueOf(accent)
            }
        }
    }

    private fun configureAddButton(adapter: TextFileListAdapter, editing: Boolean) {
        val button = requireActivity().findViewById<com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton>(R.id.add_fab)
        button.text = if (editing) "Add DNC Card" else "Add DNC"
        button.setOnClickListener {
            if (editing) {
                val title = EditText(requireContext()).apply { hint = "DNC title" }; val number = EditText(requireContext()).apply { hint = "Map No." }
                val form = android.widget.LinearLayout(requireContext()).apply { orientation = android.widget.LinearLayout.VERTICAL; setPadding(48, 0, 48, 0); addView(number); addView(title) }
                MaterialAlertDialogBuilder(requireContext()).setTitle("Add DNC Card").setView(form).setNegativeButton("Cancel", null).setPositiveButton("Add") { _, _ ->
                    if (title.text.isNotBlank()) {
                        currentFiles = currentFiles + TextFile(id = nextDraftId--, title = title.text.toString(), mapNo = number.text.toString())
                        submitSorted(adapter)
                        binding.emptyView.visibility = View.GONE
                    }
                }.show()
            } else {
                if (currentFiles.isEmpty()) return@setOnClickListener
                quickAdd()
            }
        }
    }

    private fun quickAdd() {
        val labels = currentFiles
            .sortedWith(
                compareBy<TextFile> { if (MapGroupAccent.isBusinessMap(it.mapNo)) 1 else 0 }
                    .thenComparator { first, second -> MapNumber.compare(first.mapNo, second.mapNo) }
            )
            .map { "${it.mapNo} - ${it.title}" }
        val cardAdapter = ArrayAdapter(requireContext(), R.layout.material_dropdown_item, labels)
        val picker = android.widget.AutoCompleteTextView(requireContext()).apply {
            hint = "Search DNC card"
            setAdapter(cardAdapter)
            threshold = 0
            setDropDownBackgroundDrawable(android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = 16 * resources.displayMetrics.density
                setColor(ContextCompat.getColor(requireContext(), R.color.surface_container))
                setStroke((1 * resources.displayMetrics.density).toInt(), ContextCompat.getColor(requireContext(), R.color.outline_variant))
            })
            dropDownVerticalOffset = (6 * resources.displayMetrics.density).toInt()

            fun showAllCards() {
                cardAdapter.filter.filter("") {
                    // Filtering completes asynchronously. Posting ensures the restored adapter
                    // has been applied before opening the complete list.
                    post { showDropDown() }
                }
            }

            setOnClickListener { showAllCards() }
            setOnFocusChangeListener { _, focused ->
                if (focused && text.isNullOrEmpty()) post { showAllCards() }
            }
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: android.text.Editable?) {
                    if (s.isNullOrEmpty()) showAllCards()
                }
            })
        }
        val now = java.util.Calendar.getInstance(); val date = EditText(requireContext()).apply { hint = "Date (MM/YY)"; setText("%02d/%02d".format(now.get(java.util.Calendar.MONTH) + 1, now.get(java.util.Calendar.YEAR) % 100)); inputType = android.text.InputType.TYPE_CLASS_DATETIME or android.text.InputType.TYPE_DATETIME_VARIATION_DATE; setOnClickListener { MonthYearPicker.show(requireContext()) { setText(it) } } }; val address = EditText(requireContext()).apply { hint = "Address" }; val info = EditText(requireContext()).apply { hint = "Supporting information" }
        val form = android.widget.LinearLayout(requireContext()).apply { orientation = android.widget.LinearLayout.VERTICAL; setPadding(48, 0, 48, 0); addView(picker); addView(date); addView(address); addView(info) }
        MaterialAlertDialogBuilder(requireContext()).setTitle("Add DNC entry").setView(form).setNegativeButton("Cancel", null).setPositiveButton("Add") { _, _ -> val value = date.text.toString(); val selected = currentFiles.firstOrNull { "${it.mapNo} - ${it.title}" == picker.text.toString() }; if (selected == null) android.widget.Toast.makeText(requireContext(), "DNC was not added: select a card", android.widget.Toast.LENGTH_SHORT).show() else if (value.isBlank()) android.widget.Toast.makeText(requireContext(), "DNC was not added: enter a date", android.widget.Toast.LENGTH_SHORT).show() else if (!com.example.mapasssist.data.DncDate.isValid(value)) android.widget.Toast.makeText(requireContext(), "DNC was not added: date must be MM/YY", android.widget.Toast.LENGTH_SHORT).show() else { val entries = com.example.mapasssist.data.DncEntryCodec.decode(selected.entriesJson).toMutableList(); entries += com.example.mapasssist.data.DncEntry(com.example.mapasssist.data.DncDate.normalize(value), address.text.toString(), info.text.toString()); viewModel.update(selected.copy(entriesJson = com.example.mapasssist.data.DncEntryCodec.encode(entries), lastModified = System.currentTimeMillis())); android.widget.Toast.makeText(requireContext(), "DNC added", android.widget.Toast.LENGTH_SHORT).show() } }.show()
    }

    private fun submitSorted(adapter: TextFileListAdapter) {
        adapter.setGroupMapNumbers(currentFiles.map { it.mapNo })
        val sorted = when {
            sortAlphabetically -> currentFiles.sortedBy { it.title.lowercase() }
            sortNumerically -> currentFiles.sortedWith(
                compareBy<TextFile> { if (MapGroupAccent.isBusinessMap(it.mapNo)) 1 else 0 }
                    .thenComparator { first, second -> MapNumber.compare(first.mapNo, second.mapNo) }
            )
            else -> currentFiles.sortedByDescending { it.lastModified }
        }
        adapter.submitList(sorted.filter { file ->
            searchQuery.isBlank() || "${file.mapNo} ${file.title}".contains(searchQuery, ignoreCase = true)
        })
    }

    private fun stageUpdate(adapter: TextFileListAdapter, file: TextFile) {
        if (file.id > 0) stagedUpdates[file.id] = file
        currentFiles = currentFiles.map { if (it.id == file.id) file else it }
        submitSorted(adapter)
        binding.emptyView.visibility = if (currentFiles.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun stageDelete(adapter: TextFileListAdapter, file: TextFile) {
        if (file.id > 0) {
            stagedDeletes[file.id] = file
            stagedUpdates.remove(file.id)
        }
        currentFiles = currentFiles.filterNot { it.id == file.id }
        submitSorted(adapter)
        binding.emptyView.visibility = if (currentFiles.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun confirmStagedChanges(adapter: TextFileListAdapter) {
        val hasChanges = stagedUpdates.isNotEmpty() || stagedDeletes.isNotEmpty() || currentFiles.any { it.id < 0 }
        if (!hasChanges) { leaveEditMode(adapter); return }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Apply DNC card changes?")
            .setMessage("Your changes will be saved permanently. Export a local backup first if you are unsure.")
            .setNegativeButton("Keep editing", null)
            .setPositiveButton("Confirm changes") { _, _ ->
                stagedDeletes.values.forEach(viewModel::delete)
                stagedUpdates.filterKeys { it !in stagedDeletes }.values.forEach(viewModel::update)
                currentFiles.filter { it.id < 0 }.forEach { viewModel.insert(it.copy(id = 0)) }
                stagedUpdates.clear(); stagedDeletes.clear()
                leaveEditMode(adapter)
            }
            .show()
    }

    private fun leaveEditMode(adapter: TextFileListAdapter) {
        adapter.editMode = false
        binding.editCardsButton.setIconResource(R.drawable.ic_edit)
        binding.editCardsButton.backgroundTintList = ColorStateList.valueOf(android.graphics.Color.TRANSPARENT)
        binding.editCardsButton.iconTint = ColorStateList.valueOf(AccentPreferences.control(requireContext()))
        requireActivity().findViewById<com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton>(R.id.add_fab).extend()
        configureAddButton(adapter, false)
    }

    private fun shareMapAndDnc(file: TextFile) {
        viewLifecycleOwner.lifecycleScope.launch {
            val mapUri = withContext(Dispatchers.IO) { MapFileLocator.find(requireContext(), file.mapNo) }
            if (mapUri == null) {
                android.widget.Toast.makeText(requireContext(), "No map image found for map ${file.mapNo}", android.widget.Toast.LENGTH_SHORT).show()
            } else {
                DncImageExporter.shareWithMap(requireContext(), file, mapUri)
            }
        }
    }

    private fun configureToolbarMenu(adapter: TextFileListAdapter) {
        val toolbar = requireActivity().findViewById<com.google.android.material.appbar.MaterialToolbar>(R.id.toolbar)
        if (_binding == null || findNavController().currentDestination?.id != R.id.FirstFragment) return
        toolbar.menu.clear()
        val searchView = SearchView(requireContext()).apply {
                queryHint = "Search DNC cards"
                setOnQueryTextListener(object : SearchView.OnQueryTextListener {
                    override fun onQueryTextSubmit(query: String) = true
                    override fun onQueryTextChange(query: String): Boolean { searchQuery = query; submitSorted(adapter); return true }
                })
        }
        toolbar.menu.add(0, 1001, 2, "Search").apply {
                setIcon(R.drawable.ic_search)
                actionView = searchView
                setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_ALWAYS or android.view.MenuItem.SHOW_AS_ACTION_COLLAPSE_ACTION_VIEW)
                setOnActionExpandListener(object : android.view.MenuItem.OnActionExpandListener {
                    override fun onMenuItemActionExpand(item: android.view.MenuItem): Boolean { toolbar.title = ""; return true }
                    override fun onMenuItemActionCollapse(item: android.view.MenuItem): Boolean { searchQuery = ""; submitSorted(adapter); toolbar.title = getString(R.string.app_name); return true }
                })
        }
        toolbar.menu.add(0, 1002, 1, "History").apply {
            setIcon(R.drawable.ic_history)
            setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_ALWAYS)
        }
        toolbar.menu.add("Export all…").apply {
                setIcon(R.drawable.ic_more)
                setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_NEVER)
        }
        toolbar.setOnMenuItemClickListener {
                if (it.title == "History") {
                    SharedActivityDialog.show(requireContext())
                    true
                } else if (it.title == "Export all…") {
                    MaterialAlertDialogBuilder(requireContext())
                        .setTitle("Export all DNC cards?")
                        .setMessage("This will save a PNG image for every DNC card in Downloads/Map Assist. Existing exports with the same name will be replaced.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Export All") { _, _ -> DncImageExporter.downloadAll(requireContext(), currentFiles) }
                        .show()
                    true
                } else false
        }
    }

    override fun onResume() {
        super.onResume()
        view?.post { cardAdapter?.let(::configureToolbarMenu) }
    }

    override fun onDestroyView() {
        // Do not clear a menu that the arriving Maps tab has already installed.
        if (findNavController().currentDestination?.id == R.id.FirstFragment) {
            requireActivity().findViewById<com.google.android.material.appbar.MaterialToolbar>(R.id.toolbar).menu.clear()
        }
        super.onDestroyView()
        _binding = null
        cardAdapter = null
    }
}
