-- Regression tests for resuming after comparisons and concatenations.

-- A resumed comparison must close upvalues when its branch exits a scope.
do
	local yield_compare = false
	local compare_mt = {
		__lt = function(a, b)
			if yield_compare then
				coroutine.yield()
				yield_compare = false
				return true -- __le falls back to not (b < a), so this is false
			end
			return false
		end,
	}
	local obj1 = setmetatable({}, compare_mt)
	local obj2 = setmetatable({}, compare_mt)

	run(function()
		local getters = {}
		local iterations = 0
		repeat
			local captured = "before-" .. iterations
			getters[iterations] = function() return captured end
			iterations = iterations + 1
			yield_compare = iterations == 1
		until obj1 <= obj2

		local after = "after"
		assertEquals(2, iterations)
		assertEquals("before-0", getters[0]())
		assertEquals("before-1", getters[1]())
		assertEquals("after", after)
	end)
end

-- A resumed concatenation must restore the stack top used by later multret instructions.
do
	local concat_mt = {
		__concat = function(a, b)
			coroutine.yield()
			return "ok"
		end,
	}
	local t = setmetatable({}, concat_mt)

	run(function()
		local function multi() return 1, 2 end
		local list = { t .. "a", multi() }
		assertEquals("ok", list[1])
		assertEquals(1, list[2])
		assertEquals(2, list[3])
		assertEquals(3, #list)
	end)
end
