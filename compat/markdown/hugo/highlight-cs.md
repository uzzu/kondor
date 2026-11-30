```cs
using System;
using System.Collections.Generic;

namespace Example
{
    [Serializable]
    public sealed class Case<T> where T : class
    {
        // 日本語のコメント
        private readonly List<T> items = new List<T>();
        public int Count => items.Count;

        public void Add(T item) { items.Add(item); }

        #region Helpers
        public static string Describe(object o) => $"value: {o}" + @"C:\path" + 'c' + 0x1F + 1.5e3f;
        #endregion

        /* block
           comment */
        public async Task<bool> RunAsync() { await Task.Delay(10); return true; }
    }
}
```

```csharp
var x = new { A = 1, B = "two" };
if (x.A >= 1 && x.B != null) Console.WriteLine("ok");
```
