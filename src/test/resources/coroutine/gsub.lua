-- Ensure that yielding within a gsub works as expected
run(function()
	local result, count = ("hello world"):gsub("%w", function(entry)
		local x = coroutine.yield(entry)
		return x:upper()
	end)

	assertEquals("HELLO WORLD", result)
	assertEquals(10, count)
end)

-- Yielding replacements which return nil/false must preserve the match offset
run(function()
	local result, count = ("xa"):gsub("a", function(entry)
		coroutine.yield(entry)
		return nil
	end)
	assertEquals("xa", result)
	assertEquals(1, count)

	result, count = ("xb"):gsub("b", function(entry)
		coroutine.yield(entry)
		return false
	end)
	assertEquals("xb", result)
	assertEquals(1, count)
end)

-- Yielding replacements on empty matches must not repeat or skip characters
run(function()
	local result, count = ("ab"):gsub("", function(entry)
		coroutine.yield(entry)
		return "-"
	end)
	assertEquals("-a-b-", result)
	assertEquals(3, count)
end)

-- Yielding replacement at a non-zero offset
run(function()
	local result, count = ("xaa"):gsub("a", function(entry)
		coroutine.yield(entry)
		return "R"
	end)
	assertEquals("xRR", result)
	assertEquals(2, count)
end)
